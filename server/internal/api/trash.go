package api

import (
	"encoding/json"
	"errors"
	"io/fs"
	"net/http"
	"slices"

	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// Trash is POST /Items/Trash: one press for the second copies of a season, and one Undo.
func (h RemovalHandler) Trash(w http.ResponseWriter, r *http.Request) {
	var req struct{ Ids []string }
	if json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&req) != nil || len(req.Ids) == 0 {
		writeJSON(w, http.StatusBadRequest, errorBody{"name what goes to the Trash"})
		return
	}
	for i, id := range req.Ids {
		if req.Ids[i] = store.NormalizeID(id); req.Ids[i] == "" {
			writeJSON(w, http.StatusBadRequest, errorBody{"bad item id"})
			return
		}
	}
	h.trash(w, req.Ids)
}

// addNew keeps each once: a show and one of its own episodes can both be asked for.
func addNew(list, more []string) []string {
	for _, one := range more {
		if !slices.Contains(list, one) {
			list = append(list, one)
		}
	}
	return list
}

// trash moves every file under these titles, or none of them.
func (h RemovalHandler) trash(w http.ResponseWriter, titles []string) {
	var ids, paths []string
	for _, title := range titles {
		under, files, err := h.Store.PathsUnder(title)
		if errors.Is(err, store.ErrDriveAway) {
			writeJSON(w, http.StatusConflict, errorBody{"The drive with these files isn't connected, so nothing was deleted."})
			return
		}
		if err != nil {
			h.Log.Error("trash: its files could not be listed", "item", title, "error", err)
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not list files"})
			return
		}
		if len(under) == 0 {
			writeJSON(w, http.StatusNotFound, errorBody{"no such item"})
			return
		}
		ids, paths = addNew(ids, under), addNew(paths, files)
	}
	// Files first, rows second. If the Trash refuses — a network share with
	// no Trash — what already moved goes back, nothing is dropped from the
	// catalogue, and the answer says why.
	rows, err := h.Store.Keep(ids)
	if err != nil {
		h.Log.Error("trash: what is known of it could not be read", "items", len(ids), "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"the library could not be read, so nothing was moved"})
		return
	}
	record := trashRecord{Rows: rows}
	for _, path := range paths {
		target, err := media.Trash(path)
		if errors.Is(err, fs.ErrNotExist) {
			continue
		}
		if err != nil {
			h.Log.Error("trash failed", "path", path, "error", err)
			for i := len(record.Moves) - 1; i >= 0; i-- {
				if back := media.PutBack(record.Moves[i].To, record.Moves[i].From); back != nil {
					h.Log.Error("could not be put back out of the Trash", "path", record.Moves[i].From, "error", back)
				}
			}
			writeJSON(w, http.StatusConflict, errorBody{err.Error()})
			return
		}
		record.Moves = append(record.Moves, trashMove{From: path, To: target})
	}
	trashed := len(record.Moves)
	rememberTrash(record)
	if err := h.Store.Purge(ids); err != nil {
		h.Log.Error("purge failed", "items", len(ids), "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"files moved to the Trash but the catalogue could not be updated"})
		return
	}
	h.Log.Info("deleted to trash", "titles", len(titles), "files", trashed, "rows", len(ids))
	writeJSON(w, http.StatusOK, map[string]int{"Trashed": trashed, "Removed": len(ids)})
}
