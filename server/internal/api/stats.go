package api

import (
	"net/http"
	"time"

	"lumiere-server/internal/store"
)

// Stats is GET /Lumiere/Stats[?private=1]: the storage page — what takes the
// room and what could go, for one room (level 20). An unreadable library is a
// 500, never an empty page that reads as "nothing to free".
func (h CollectionSuggestHandler) Stats(w http.ResponseWriter, r *http.Request) {
	private := r.URL.Query().Get("private") == "1"
	rooms := h.Store.LibraryRooms(h.privateViews())
	titles, err := h.Store.StatTitles(private, rooms)
	if err != nil {
		h.Log.Error("stats: could not read the library", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
		return
	}
	writeJSON(w, http.StatusOK, store.BuildStats(titles, time.Now(), 30))
}
