package api

import (
	"encoding/json"
	"errors"
	"net/http"
	"strings"

	"lumiere-server/internal/scanner"
	"lumiere-server/internal/store"
)

// follow writes a move into the rows. False leaves it to a scan, which the client then asks for.
func (h HealthHandler) follow(moves []store.Move) bool {
	_, left, err := (&scanner.Scanner{Store: h.Store, Log: h.Log}).FollowMoves(moves)
	if err != nil {
		h.Log.Error("a move could not be written down; a scan will", "error", err)
	}
	return err == nil && left == 0
}

// Followed is POST /Lumiere/Items/Followed {"Moves": [{"From", "To"}]} — what was moved in Finder,
// told by the app, which hears of it from macOS as it happens. Nothing on the disk is touched, and
// nothing is believed that the disk does not show. The answer holds the moves that were followed.
func (h HealthHandler) Followed(w http.ResponseWriter, r *http.Request) {
	var body struct{ Moves []store.Move }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&body); err != nil || len(body.Moves) == 0 || len(body.Moves) > 1000 {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	followed, left, err := (&scanner.Scanner{Store: h.Store, Log: h.Log}).FollowMoves(body.Moves)
	if err != nil {
		h.Log.Error("moves in Finder could not be written down", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
		return
	}
	h.Log.Info("followed moves made in Finder", "moves", len(followed), "left_for_the_scan", left)
	writeJSON(w, http.StatusOK, movedItems{Moved: len(followed), Moves: followed, Settled: left == 0})
}

// refusal is why something was not moved, without its name.
func refusal(err error) string {
	if errors.Is(err, errUnread) {
		return "the library could not be read"
	}
	for _, why := range []string{"no file behind", "in another library", "not on disk", "inside itself", "already in", "another drive"} {
		if strings.Contains(err.Error(), why) {
			return why
		}
	}
	return "the disk refused"
}
