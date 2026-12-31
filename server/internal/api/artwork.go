package api

import (
	"context"
	"crypto/sha256"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"log/slog"
	"net/http"
	"os"
	"strings"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
)

// ArtworkHandler is choosing, replacing and removing an item's picture.
//
// Four endpoints Lumiere has always called and this server never answered: the
// menu offered "Choose Artwork…" and the request 404'd, so the sheet opened
// empty and nothing anyone picked was ever applied. Removing was worse — a 405,
// which the client had no reason to treat differently from a refusal.
//
// They are answerable now because the server holds a provider key of its own.
// Before that there was nothing to list.
type ArtworkHandler struct {
	Store    *store.Store
	DataDir  string
	ImageDir string
	Log      *slog.Logger
}

// Remote is GET /Items/{id}/RemoteImages.
//
// What a provider has for this title. Empty rather than an error where the item
// was never matched or no key is set: the sheet then says it found nothing,
// which is true, instead of showing a failure for a library that simply has no
// provider behind it. A provider that did not answer is an error.
func (h ArtworkHandler) Remote(w http.ResponseWriter, r *http.Request) {
	itemID := store.NormalizeID(r.PathValue("id"))
	wanted := caseInsensitive(r.URL.Query())("type")
	if wanted == "" {
		wanted = "Primary"
	}

	empty := map[string]any{"Images": []any{}, "TotalRecordCount": 0}
	token := metadata.ReadToken(h.DataDir)
	if itemID == "" || token == "" {
		writeJSON(w, http.StatusOK, empty)
		return
	}

	tmdbID, err := h.Store.ProviderID(itemID, "Tmdb")
	if unread(w, h.Log, err) {
		return
	}
	if tmdbID == "" {
		writeJSON(w, http.StatusOK, empty)
		return
	}

	item, err := h.Store.ItemByID(itemID)
	if unread(w, h.Log, err) {
		return
	}
	if err != nil {
		writeJSON(w, http.StatusOK, empty)
		return
	}
	kind := "movie"
	if item.Type == "Series" || item.Type == "Season" || item.Type == "Episode" {
		kind = "tv"
	}

	images, err := metadata.NewTMDB(token).Images(r.Context(), kind, tmdbID)
	if err != nil {
		h.Log.Info("artwork: provider lookup failed", "item", itemID, "error", err)
		writeJSON(w, http.StatusBadGateway, errorBody{"the movie database did not answer"})
		return
	}

	// Jellyfin's shape, because that is what the client decodes.
	type wire struct {
		ProviderName    string  `json:"ProviderName"`
		Url             string  `json:"Url"`
		ThumbnailUrl    string  `json:"ThumbnailUrl"`
		Type            string  `json:"Type"`
		Width           int     `json:"Width"`
		Height          int     `json:"Height"`
		Language        string  `json:"Language,omitempty"`
		CommunityRating float64 `json:"CommunityRating,omitempty"`
	}
	out := []wire{}
	for _, image := range images {
		if !strings.EqualFold(image.Kind, wanted) {
			continue
		}
		out = append(out, wire{
			ProviderName: "TheMovieDb", Url: image.URL, ThumbnailUrl: image.Thumb,
			Type: image.Kind, Width: image.Width, Height: image.Height,
			Language: image.Language, CommunityRating: image.Rating,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"Images": out, "TotalRecordCount": len(out),
	})
}

// Download is POST /Items/{id}/RemoteImages/Download — apply a chosen picture.
func (h ArtworkHandler) Download(w http.ResponseWriter, r *http.Request) {
	itemID := store.NormalizeID(r.PathValue("id"))
	get := caseInsensitive(r.URL.Query())
	raw, kind := get("imageurl"), get("type")
	if kind == "" {
		kind = "Primary"
	}
	// Named by the request, and part of the file name it is saved under: only
	// the kinds there are, as the upload routes already insist.
	if kind = imageKind(kind); kind == "" {
		writeJSON(w, http.StatusBadRequest, errorBody{"unknown image kind"})
		return
	}
	if itemID == "" || raw == "" {
		writeJSON(w, http.StatusBadRequest, errorBody{"no image named"})
		return
	}

	// The same allowlist and redirect policy identify uses. This URL arrives in
	// a request, and a picker is exactly where one could arrive from anywhere.
	if err := h.fetch(r.Context(), itemID, kind, raw); err != nil {
		h.Log.Info("artwork: not applied", "item", itemID, "reason", err)
		writeJSON(w, http.StatusBadRequest, errorBody{err.Error()})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// Upload is POST /Items/{id}/Images/{kind} — a file from the user's own Mac.
//
// The body is base64, not raw bytes, with the real image type in Content-Type.
// That is Jellyfin's documented quirk and every client follows it; matching it
// is what lets Lumiere's existing upload path work unchanged.
func (h ArtworkHandler) Upload(w http.ResponseWriter, r *http.Request) {
	itemID := store.NormalizeID(r.PathValue("id"))
	kind := imageKind(r.PathValue("kind"))
	if itemID == "" || kind == "" {
		http.NotFound(w, r)
		return
	}

	encoded, err := readWhole(r.Body, mostPicture*4/3+4)
	if errors.Is(err, errTooLarge) {
		writeJSON(w, http.StatusRequestEntityTooLarge, errorBody{err.Error()})
		return
	}
	if err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	body, err := base64.StdEncoding.DecodeString(string(encoded))
	if err != nil {
		// Some clients send raw bytes. Accepting both is cheaper than being
		// right about which one this was.
		body = encoded
	}

	// By its bytes, not the header. A poster saved from a browser is a
	// WebP more often than not, whatever its name says, and the file was
	// being written as .jpg with WebP inside.
	picture, err := metadata.PictureOf(body)
	if err != nil {
		writeJSON(w, http.StatusUnsupportedMediaType, errorBody{"that file is not a JPEG, PNG or WebP picture"})
		return
	}
	if err := h.store(itemID, kind, picture); err != nil {
		h.Log.Error("artwork: upload failed", "item", itemID, "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not store the image"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// Delete is DELETE /Items/{id}/Images/{kind} — remove it entirely.
//
// The row goes, and so does the file where this server fetched it. A wrong
// poster you overwrite is still there; a wrong poster you delete is gone, and
// the difference is the whole reason the client offers both.
func (h ArtworkHandler) Delete(w http.ResponseWriter, r *http.Request) {
	itemID := store.NormalizeID(r.PathValue("id"))
	kind := imageKind(r.PathValue("kind"))
	if itemID == "" || kind == "" {
		http.NotFound(w, r)
		return
	}

	var path string
	_ = h.Store.DB.QueryRow(
		`SELECT path FROM image WHERE item_id = ? AND kind = ?`, itemID, kind,
	).Scan(&path)

	if _, err := h.Store.DB.Exec(
		`DELETE FROM image WHERE item_id = ? AND kind = ?`, itemID, kind,
	); err != nil {
		h.Log.Error("artwork: delete failed", "item", itemID, "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not remove it"})
		return
	}

	h.removeUnshown(path)
	// Kept removed: no automatic pass puts this kind back. See the
	// image_keep_removed trigger.
	h.Store.DB.Exec(`INSERT OR IGNORE INTO item_value (item_id, kind, value) VALUES (?, 'art:removed', ?)`, itemID, kind)
	w.WriteHeader(http.StatusNoContent)
}

// removeUnshown deletes a picture's file: only one this server wrote, and only when
// nothing else shows it, as a season does that borrows its first episode's.
func (h ArtworkHandler) removeUnshown(path string) {
	if path == "" || !safefs.Inside(h.ImageDir, path) {
		return
	}
	var shown int
	if err := h.Store.DB.QueryRow(`SELECT count(*) FROM image WHERE path = ?`, path).Scan(&shown); err == nil && shown == 0 {
		os.Remove(path)
	}
}

func (h ArtworkHandler) fetch(ctx context.Context, itemID, kind, raw string) error {
	picture, err := fetchPicture(ctx, raw)
	if err != nil {
		return err
	}
	return h.store(itemID, kind, picture)
}

// imageKind accepts the types this server stores, and nothing else: the kind
// becomes part of a filename.
func imageKind(raw string) string {
	switch strings.ToLower(raw) {
	case "primary":
		return "Primary"
	case "backdrop":
		return "Backdrop"
	case "thumb":
		return "Thumb"
	case "logo":
		return "Logo"
	default:
		return ""
	}
}

// contentTag is the cache key a picture is served under.
func contentTag(body []byte) string {
	sum := sha256.Sum256(body)
	return hex.EncodeToString(sum[:16])
}
