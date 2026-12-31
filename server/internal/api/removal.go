package api

import (
	"log/slog"
	"net/http"
	"strings"

	"lumiere-server/internal/store"
)

// RemovalHandler: taking content out of the library.
//
//	DELETE /Items/{id}                 — remove; files untouched, restorable
//	DELETE /Items/{id}?permanent=true  — to the Trash, and gone from here
//	POST   /Items/Trash {"Ids": [...]} — several to the Trash, all with one Undo
//	POST   /Items/{id}/Restore
//	GET    /Items/Removed[?Room=private]
//
// The plural DELETE /Items?ids= stays what it was: collections and playlists
// only. Media leaves through this route or not at all, and the two operations
// are separate words so nobody reaches for the wrong one.
type RemovalHandler struct {
	Store *store.Store
	Log   *slog.Logger
}

func (h RemovalHandler) Delete(w http.ResponseWriter, r *http.Request) {
	id := store.NormalizeID(r.PathValue("id"))
	if id == "" {
		writeJSON(w, http.StatusBadRequest, errorBody{"bad item id"})
		return
	}
	permanent := strings.EqualFold(caseInsensitive(r.URL.Query())("permanent"), "true")
	if !permanent {
		moved, err := h.Store.Remove(id)
		if err != nil {
			h.Log.Error("remove failed", "item", id, "error", err)
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not remove"})
			return
		}
		if moved == 0 {
			writeJSON(w, http.StatusNotFound, errorBody{"no such item"})
			return
		}
		h.Log.Info("removed from library", "item", id, "rows", moved)
		writeJSON(w, http.StatusOK, map[string]int{"Removed": moved})
		return
	}

	h.trash(w, []string{id})
}

func (h RemovalHandler) Restore(w http.ResponseWriter, r *http.Request) {
	id := store.NormalizeID(r.PathValue("id"))
	restored, err := h.Store.Restore(id)
	if unread(w, h.Log, err) {
		return
	}
	if err != nil || restored == 0 {
		writeJSON(w, http.StatusNotFound, errorBody{"nothing to restore"})
		return
	}
	h.Log.Info("restored", "item", id, "rows", restored)
	writeJSON(w, http.StatusOK, map[string]int{"Restored": restored})
}

// Removed lists one room's, and how many more are the other's.
func (h RemovalHandler) Removed(w http.ResponseWriter, r *http.Request) {
	rooms, err := h.Store.LibraryRooms()
	var all []store.RemovedItem
	if err == nil {
		all, err = h.Store.Removed()
	}
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not list"})
		return
	}
	items := []store.RemovedItem{}
	for _, it := range all {
		if rooms.In(it.Folder, inRoom(r)) {
			items = append(items, it)
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{"Items": items, "TotalRecordCount": len(items),
		"Elsewhere": len(all) - len(items)})
}
