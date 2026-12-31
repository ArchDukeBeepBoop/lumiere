package api

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"lumiere-server/internal/media"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// ItemRefreshHandler is POST /Items/{id}/Refresh: one item, looked up again, for Refresh
// Metadata and (`replaceAllMetadata=true`) Replace Metadata and Artwork.
//
// Refresh fills what is missing. Replace puts what the title's match says in the place of
// what is there, once it has come: see metadata.Enricher.Again. Neither touches the name: a
// title is the one field a look-up is never trusted to overwrite here, and Identify is the
// command for changing it.
type ItemRefreshHandler struct {
	Store    *store.Store
	DataDir  string
	ImageDir string
	Log      *slog.Logger
}

const (
	errNoKey    metadata.Refusal = "no TMDB key set on the server"
	errNoSeries metadata.Refusal = "this collection has no film series to take artwork from, and Identify can choose one"
)

func (h ItemRefreshHandler) Refresh(w http.ResponseWriter, r *http.Request) {
	itemID := store.NormalizeID(r.PathValue("id"))
	if itemID == "" {
		writeJSON(w, http.StatusBadRequest, errorBody{"bad item id"})
		return
	}
	get := caseInsensitive(r.URL.Query())
	over := metadata.Gaps
	if strings.EqualFold(get("ReplaceAllMetadata"), "true") || strings.EqualFold(get("ReplaceAllImages"), "true") {
		over = metadata.Everything
	}

	var item metadata.Pending
	err := h.Store.DB.QueryRow(`
		SELECT id, type, name, COALESCE(production_year, 0) FROM item WHERE id = ?`, itemID,
	).Scan(&item.ID, &item.Type, &item.Name, &item.Year)
	if unread(w, h.Log, err) {
		return
	}
	if err != nil {
		writeJSON(w, http.StatusNotFound, errorBody{"no such item"})
		return
	}

	// Seen through although the page that asked has been left.
	ctx, cancel := context.WithTimeout(context.WithoutCancel(r.Context()), 3*time.Minute)
	defer cancel()
	err = h.again(ctx, item, over)
	// Whatever is still bare gets a frame of its own, the same as after a scan.
	if err := media.FrameIfBare(h.Store.DB, media.FindFFmpeg(), h.ImageDir, itemID); err != nil {
		h.Log.Info("refresh: no frame", "item", itemID, "error", err)
	}
	var refused metadata.Refusal
	switch {
	case err == nil:
		w.WriteHeader(http.StatusNoContent)
	case errors.As(err, &refused):
		writeJSON(w, http.StatusConflict, errorBody{refused.Error()})
	default:
		h.Log.Warn("refresh: not finished", "item", itemID, "error", err)
		writeJSON(w, http.StatusBadGateway, errorBody{"the movie database did not answer everything"})
	}
}

func (h ItemRefreshHandler) again(ctx context.Context, item metadata.Pending, over metadata.Over) error {
	switch item.Type {
	case "Movie", "Series", "Season", "Episode", "BoxSet":
	default:
		return nil // nothing looks these up
	}
	token := metadata.ReadToken(h.DataDir)
	if token == "" {
		return errNoKey
	}
	e := &metadata.Enricher{Store: h.Store, TMDB: metadata.NewTMDB(token), ImageDir: h.ImageDir, Log: h.Log}
	if item.Type != "BoxSet" {
		return e.Again(ctx, item, over)
	}
	if err := e.LookedUp(item.ID); err != nil {
		return err
	}
	series, err := h.Store.ItemValue(item.ID, "tmdb_collection")
	if err != nil {
		return err
	}
	if series == "" {
		return errNoSeries
	}
	return CollectionSuggestHandler{Store: h.Store, DataDir: h.DataDir, Log: h.Log}.dress(ctx, e.TMDB, item.ID, series, over)
}
