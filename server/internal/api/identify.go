package api

import (
	"context"
	"database/sql"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/safefs"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"strconv"
	"strings"

	"lumiere-server/internal/store"
)

// IdentifyHandler applies a match the user picked in Lumiere's identify sheet.
//
// This is the endpoint "identify" has always meant, and the one thing about it
// worth knowing is where the work happens. Lumiere searches the provider
// *itself*, with the key the user pasted into its settings, and sends the answer
// here: the ids, the corrected title and year, and a poster URL. Nothing in this
// server needs a TMDB key, because the client already did the part that needs one.
//
// So this does not scrape. It writes down what it was told and fetches the one
// picture named in the request. Overview, cast and backdrops are the scraper's
// job and there is no scraper here — a title corrected from "Movie 2019 1080p"
// to its real name, with the right poster, is most of what anyone opens this
// sheet for.
type IdentifyHandler struct {
	Store    *store.Store
	DataDir  string
	ImageDir string
	Log      *slog.Logger
}

type identifyRequest struct {
	ProviderIds        map[string]string `json:"ProviderIds"`
	Name               string            `json:"Name"`
	ProductionYear     *int              `json:"ProductionYear"`
	ImageURL           string            `json:"ImageUrl"`
	SearchProviderName string            `json:"SearchProviderName"`
}

// artworkHosts is where a poster may be fetched from.
//
// An allowlist because this is the one place the server makes an outbound
// request to a URL that arrived in a request body. The client only ever produces
// these, and without the list a mistake — or anything that ever reaches this
// endpoint by another route — could ask the server to fetch an address inside
// the network it is running on and report what came back.
var artworkHosts = map[string]bool{
	"image.tmdb.org":       true,
	"artworks.thetvdb.com": true,
	// TVmaze's posters, for a show identified there. See the app's ProviderSearch+TVmaze.
	"static.tvmaze.com": true,
}

// Apply is POST /Items/RemoteSearch/Apply/{itemId}.
func (h IdentifyHandler) Apply(w http.ResponseWriter, r *http.Request) {
	itemID := store.NormalizeID(r.PathValue("itemId"))
	if itemID == "" {
		http.NotFound(w, r)
		return
	}

	var req identifyRequest
	if err := json.NewDecoder(io.LimitReader(r.Body, 1<<20)).Decode(&req); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}

	if err := h.Store.ApplyIdentification(itemID, store.Identification{
		Name:        strings.TrimSpace(req.Name),
		Year:        req.ProductionYear,
		ProviderIDs: req.ProviderIds,
	}); err != nil {
		if errors.Is(err, store.ErrNoItem) {
			http.NotFound(w, r)
			return
		}
		h.Log.Error("identify failed", "error", err, "item", itemID)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not apply"})
		return
	}

	h.rematch(r.Context(), itemID)

	// Artwork last and best-effort: a title corrected without its poster is a
	// success with a gap, and failing the whole call would undo nothing — the
	// name is already written.
	if req.ImageURL != "" {
		if err := h.fetchPoster(r.Context(), itemID, req.ImageURL); err != nil {
			h.Log.Info("identify: poster not fetched", "reason", err, "item", itemID)
		}
	}

	// A season identified by hand: its poster and its episodes' stills come
	// from the show it now names, right away rather than at the next pass.
	// See PendingSeasons for how the season's own match outranks its show's.
	if tmdb := req.ProviderIds["Tmdb"]; tmdb != "" {
		h.enrichSeason(r.Context(), itemID, req.ProviderIds["TmdbSeason"])
	}

	// A show: its backdrop and seasons follow the new match. See reArtShow.
	h.reArtShow(r.Context(), itemID, req.ProviderIds["Tmdb"])

	h.Log.Info("identified", "item", itemID, "provider", req.SearchProviderName)
	w.WriteHeader(http.StatusNoContent)
}

// rematch reads the new match's own text now, so the page is right when the sheet
// closes. If it cannot, the mark stays and the next pass does it.
func (h IdentifyHandler) rematch(ctx context.Context, itemID string) {
	token := metadata.ReadToken(h.DataDir)
	if token == "" {
		return
	}
	e := &metadata.Enricher{Store: h.Store, TMDB: metadata.NewTMDB(token), ImageDir: h.ImageDir, Log: h.Log}
	item := metadata.Pending{ID: itemID}
	if h.Store.DB.QueryRow(`SELECT i.type, i.name, COALESCE(i.production_year, 0), v.value FROM item i
		JOIN item_value r ON r.item_id = i.id AND r.kind = ?
		JOIN item_value v ON v.item_id = i.id AND v.kind = 'provider:Tmdb' WHERE i.id = ?`,
		store.MatchRefreshKind, itemID).Scan(&item.Type, &item.Name, &item.Year, &item.TmdbID) != nil {
		return
	}
	if _, err := e.Rematch(ctx, item); err != nil {
		h.Log.Info("identify: the match's text waits for the next pass", "item", itemID, "reason", err)
	}
}

// enrichSeason gives a season matched by hand its poster and its episodes' titles, text and
// stills, from the show it now names. What was picked by hand stays, the poster chosen with
// the match first of all.
func (h IdentifyHandler) enrichSeason(ctx context.Context, itemID, number string) {
	var kind string
	var index sql.NullInt64
	if err := h.Store.DB.QueryRow(
		`SELECT type, index_number FROM item WHERE id = ?`, itemID).Scan(&kind, &index); err != nil || kind != "Season" {
		return
	}
	// A season without a number is the first of the show it was matched to.
	if n, err := strconv.Atoi(number); (err != nil || n <= 0) && index.Int64 <= 0 {
		h.Store.SetItemValue(itemID, "provider:TmdbSeason", "1")
	}
	h.clearAutomatic(itemID, "Primary") // another show's
	h.Store.SetItemValue(itemID, "provider:none", "")
	err := error(errNoKey)
	if token := metadata.ReadToken(h.DataDir); token != "" {
		e := &metadata.Enricher{Store: h.Store, TMDB: metadata.NewTMDB(token), ImageDir: h.ImageDir, Log: h.Log}
		err = e.Again(ctx, metadata.Pending{ID: itemID, Type: "Season"}, metadata.Automatic)
	}
	if err != nil {
		h.Log.Info("identify: the season waits for the next pass", "item", itemID, "reason", err)
		if err := (&metadata.Enricher{Store: h.Store}).ReleaseSeason(itemID); err != nil {
			h.Log.Error("identify: the season's episodes keep the old match's text", "item", itemID, "error", err)
		}
	}
}

// allowedArtworkURL decides whether a poster URL may be fetched at all.
//
// Separate from the fetch so the decision can be tested without a network: the
// list is the security boundary, and a test that has to reach TMDB to check it
// is one that passes when the machine is offline.
func allowedArtworkURL(raw string) (*url.URL, error) {
	u, err := url.Parse(raw)
	if err != nil || u.Scheme != "https" || !artworkHosts[strings.ToLower(u.Hostname())] {
		return nil, errUnknownArtworkHost
	}
	return u, nil
}

func (h IdentifyHandler) fetchPoster(ctx context.Context, itemID, raw string) error {
	picture, err := fetchPicture(ctx, raw)
	if err != nil {
		return err
	}
	return keepPicture(h.Store, h.ImageDir, "identified", itemID, picture)
}

// keepPicture files a downloaded poster or still under the folder that says where it came
// from. See store.PosterSource.
func keepPicture(s *store.Store, imageDir, folder, itemID string, picture metadata.Picture) error {
	dir := filepath.Join(imageDir, folder)
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	path := filepath.Join(dir, itemID+"-primary"+picture.Ext)
	if err := safefs.WriteFile(dir, path, picture.Body, 0o600); err != nil {
		return err
	}
	// The tag is the content hash, so the client's artwork cache — which keys on
	// the tag and never revalidates — busts exactly when the picture changes.
	return s.SetPrimaryImage(itemID, path, picture.Tag, len(picture.Body))
}

var (
	errUnknownArtworkHost = &identifyError{"artwork host is not one this server fetches from"}
	errPosterUnavailable  = &identifyError{"the provider did not return the poster"}
)

type identifyError struct{ msg string }

func (e *identifyError) Error() string { return e.msg }
