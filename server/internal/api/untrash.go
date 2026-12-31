package api

import (
	"net/http"
	"sync"
	"time"

	"lumiere-server/internal/media"
	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
)

// Undoing the last Move to Trash.
//
// Deleting sends the files to the Trash and drops everything the library knew of them. For
// ten minutes afterwards the server remembers what it moved and what it dropped, so Undo puts
// back both: the files where they were, and the titles with their match, their pictures,
// their collections and what was watched. After that, the Trash itself is the way back.

type trashMove struct{ From, To string }

type trashRecord struct {
	Moves []trashMove
	Rows  store.Kept
	At    time.Time
}

var (
	lastTrashMu sync.Mutex
	lastTrash   *trashRecord
)

const untrashWindow = 10 * time.Minute

func rememberTrash(r trashRecord) {
	if r.At.IsZero() {
		r.At = time.Now()
	}
	lastTrashMu.Lock()
	lastTrash = &r
	lastTrashMu.Unlock()
}

// Untrash is POST /Items/Untrash — puts back the last Move to Trash, if it
// was within the last ten minutes. Answers how many files came back.
func (h RemovalHandler) Untrash(w http.ResponseWriter, r *http.Request) {
	lastTrashMu.Lock()
	record := lastTrash
	lastTrash = nil
	lastTrashMu.Unlock()
	if record == nil || time.Since(record.At) > untrashWindow {
		writeJSON(w, http.StatusGone, errorBody{"there is nothing recent to put back, and what was deleted is still in the Trash"})
		return
	}
	back := 0
	var left []trashMove
	// Shortest paths first: a folder goes back before anything inside it.
	for i := len(record.Moves) - 1; i >= 0; i-- {
		move := record.Moves[i]
		err := media.PutBack(move.To, move.From)
		if err == nil {
			back++
			continue
		}
		h.Log.Error("could not be put back out of the Trash", "path", move.From, "error", err)
		if !safefs.Gone(move.To) {
			left = append([]trashMove{move}, left...)
		}
	}
	titles, err := h.Store.PutRowsBack(record.Rows)
	if err != nil {
		h.Log.Error("untrash: what was known of these titles was not put back", "error", err)
	}
	// Out of reach, its drive unplugged perhaps: Undo can be pressed again.
	if len(left) > 0 || err != nil {
		rememberTrash(trashRecord{Moves: left, Rows: record.Rows, At: record.At})
	}
	h.Log.Info("untrashed", "files", back, "left", len(left), "titles", titles)
	if err != nil || len(left) > 0 {
		writeJSON(w, http.StatusConflict, errorBody{"Not everything could be put back. Is its drive connected? Undo can be tried again for ten minutes."})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Restored": back})
}
