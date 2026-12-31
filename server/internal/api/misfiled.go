package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"slices"
	"sync"
	"time"

	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// MoveMisfiled is POST /Library/Health/MoveMisfiled {"Id": "..."} — moves a
// misfiled episode (and its sidecars) into the folder of the season its name
// gives. The client asks for a scan after, which follows the move so the item
// keeps its history. Undone by UndoMove.
func (h HealthHandler) MoveMisfiled(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Id  string
		Ids []string
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<16)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	ids := body.Ids
	if body.Id != "" {
		ids = append(ids, body.Id)
	}
	// All of them, one Undo: a batch that half-worked is put back whole.
	var all []store.Move
	folder := ""
	for _, id := range ids {
		moves, dest, err := h.moveOne(store.NormalizeID(id))
		all = append(all, moves...)
		if err != nil {
			rememberMove(h.takeBack(all))
			status := http.StatusConflict
			if errors.Is(err, errUnread) {
				status = http.StatusInternalServerError
			}
			writeJSON(w, status, errorBody{err.Error()})
			return
		}
		folder = dest
	}
	move := rememberMove(all)
	h.Log.Info("moved misfiled episodes", "episodes", len(ids), "files", len(all))
	writeJSON(w, http.StatusOK, map[string]any{"Folder": folder, "Files": len(all), "Episodes": len(ids), "Move": move})
}

func (h HealthHandler) moveOne(id string) ([]store.Move, string, error) {
	item, err := h.Store.ItemByID(id)
	if err != nil && !notThere(err) {
		return nil, "", errUnread
	}
	if err != nil || item.Path == "" {
		return nil, "", fmt.Errorf("no such episode")
	}
	season, _, ok := store.NamedSeason(item.Path)
	if !ok {
		return nil, "", fmt.Errorf("%s gives no season", item.Name)
	}
	folder, err := store.SeasonFolderFor(item.Path, season)
	if err != nil {
		return nil, "", err
	}
	moves, err := store.MoveWithSidecars(item.Path, folder)
	return moves, folder, err
}

// UndoMove is POST /Library/Health/UndoMove — puts the last move back. {"Move": n} puts that one
// back and no other: an Undo kept on a page may be pressed after files were moved elsewhere.
func (h HealthHandler) UndoMove(w http.ResponseWriter, r *http.Request) {
	var body struct{ Move int }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<12)).Decode(&body); err != nil && !errors.Is(err, io.EOF) {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	lastMoveMu.Lock()
	var moves []store.Move
	if body.Move == 0 || body.Move == lastMoveNo {
		moves, lastMove = lastMove, nil
	}
	lastMoveMu.Unlock()
	if len(moves) == 0 {
		writeJSON(w, http.StatusGone, errorBody{"nothing to put back"})
		return
	}
	left := h.takeBack(moves)
	if len(left) > 0 {
		lastMoveMu.Lock()
		if lastMove == nil { // the same move, with less of it to put back
			lastMove = left
		}
		lastMoveMu.Unlock()
	}
	if len(left) == len(moves) {
		writeJSON(w, http.StatusConflict, errorBody{"Nothing could be put back. Is the drive connected?"})
		return
	}
	var back []store.Move
	for _, move := range moves {
		if !slices.Contains(left, move) {
			back = append(back, store.Move{From: move.To, To: move.From})
		}
	}
	writeJSON(w, http.StatusOK, map[string]any{"Restored": len(back), "Settled": h.follow(back)})
}

var (
	lastMoveMu sync.Mutex
	lastMove   []store.Move
	// Counted from the start of the server, so that no number comes round again after a restart.
	lastMoveNo = int(time.Now().Unix())
)

// rememberMove keeps a move for Undo, and gives its number. One that moved nothing leaves the
// last there is.
func rememberMove(moves []store.Move) int {
	lastMoveMu.Lock()
	defer lastMoveMu.Unlock()
	if len(moves) == 0 {
		return 0
	}
	lastMove = moves
	lastMoveNo++
	return lastMoveNo
}

// takeBack puts files back, the last moved first, never over one that is there now. What it
// could not put back it returns.
func (h HealthHandler) takeBack(moves []store.Move) []store.Move {
	var left []store.Move
	for i := len(moves) - 1; i >= 0; i-- {
		taken, err := media.MoveNew(moves[i].To, moves[i].From)
		if taken || err != nil {
			h.Log.Error("a move could not be undone", "path", moves[i].From, "taken", taken, "error", err)
			left = append([]store.Move{moves[i]}, left...)
		}
	}
	return left
}
