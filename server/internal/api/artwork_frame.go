package api

import (
	"errors"
	"net/http"

	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// Frame is POST /Lumiere/Items/{id}/Frame — take a frame from the file and
// make it the item's picture. The app's "Use Frame from File".
func (h ArtworkHandler) Frame(w http.ResponseWriter, r *http.Request) {
	id := store.NormalizeID(r.PathValue("id"))
	err := media.FrameFor(h.Store.DB, media.FindFFmpeg(), h.ImageDir, id)
	if errors.Is(err, media.ErrNoFrame) {
		writeJSON(w, http.StatusNotFound, errorBody{"no frame could be taken from this file"})
		return
	}
	if err != nil {
		h.Log.Info("artwork: frame on request failed", "item", id, "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"the frame could not be taken"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}
