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
	var titles []store.StatTitle
	rooms, err := h.Store.LibraryRooms()
	if err == nil {
		titles, err = h.Store.StatTitles(inRoom(r), rooms)
	}
	if err != nil {
		h.Log.Error("stats: could not read the library", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
		return
	}
	writeJSON(w, http.StatusOK, store.BuildStats(titles, time.Now(), 30))
}

// Smaller is GET /Lumiere/Smaller[?private=1]: what making videos smaller has freed in one room,
// which ones, and what would free the most next (level 30).
func (h CollectionSuggestHandler) Smaller(w http.ResponseWriter, r *http.Request) {
	var out store.Smaller
	rooms, err := h.Store.LibraryRooms()
	if err == nil {
		out, err = h.Store.MadeSmaller(inRoom(r), rooms)
	}
	if err != nil {
		h.Log.Error("smaller: could not read the library", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
		return
	}
	writeJSON(w, http.StatusOK, out)
}
