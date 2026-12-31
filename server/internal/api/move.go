package api

import (
	"encoding/json"
	"errors"
	"fmt"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"syscall"

	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// MoveItems is POST /Lumiere/Items/Move {"Ids": [...], "Folder": "<folder id>"}
// (each an id or, for a folder without one, its path; a library's id is its top) — moves files (each with its sidecars) and folders into another folder of
// the same library, from the app's folder view. All or nothing: a batch that
// fails part-way is put back whole. One Undo, shared with MoveMisfiled
// (POST /Library/Health/UndoMove). The client asks for a scan after, which
// follows the move so each item keeps its history.
func (h HealthHandler) MoveItems(w http.ResponseWriter, r *http.Request) {
	var body struct {
		Ids    []string
		Folder string
	}
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&body); err != nil || body.Folder == "" || len(body.Ids) == 0 {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	dest, err := h.destination(body.Folder, body.Ids[0])
	if errors.Is(err, errUnread) {
		writeJSON(w, http.StatusInternalServerError, errorBody{err.Error()})
		return
	}
	if err != nil || dest.Path == "" {
		writeJSON(w, http.StatusNotFound, errorBody{"no such folder"})
		return
	}
	if info, err := os.Stat(dest.Path); err != nil || !info.IsDir() {
		writeJSON(w, http.StatusConflict, errorBody{dest.Name + " is not a folder on disk"})
		return
	}
	var all []store.Move
	moved := 0
	for _, id := range body.Ids {
		moves, err := h.moveInto(id, dest)
		all = append(all, moves...)
		if err != nil {
			rememberMove(h.takeBack(all))
			status := http.StatusConflict
			if errors.Is(err, errUnread) {
				status = http.StatusInternalServerError
			}
			// Which rule, never the title: six refusals in a row left nothing to go by (2026-12-30).
			h.Log.Info("move refused", "reason", refusal(err), "item", store.NormalizeID(id), "of", len(body.Ids))
			writeJSON(w, status, errorBody{err.Error()})
			return
		}
		if len(moves) > 0 {
			moved++
		}
	}
	rememberMove(all)
	settled := h.follow(all)
	h.Log.Info("moved items", "items", moved, "files", len(all), "settled", settled)
	writeJSON(w, http.StatusOK, movedItems{Moved: moved, Files: len(all), Into: dest.ID, Moves: all, Settled: settled})
}

// movedItems tells the app what went where, so that its page shows it before the scan has.
type movedItems struct {
	Moved, Files int
	Into         string // the folder's id, empty for one no row stands for
	Moves        []store.Move
	Settled      bool // the rows follow already, and no scan is needed
}

// moveInto moves one item into dest. Nothing to do when it is already there.
func (h HealthHandler) moveInto(id string, dest store.Item) ([]store.Move, error) {
	item, err := h.place(id)
	if errors.Is(err, errUnread) {
		return nil, err
	}
	if err != nil || item.Path == "" {
		return nil, fmt.Errorf("no file behind one of these")
	}
	// Within one library: a file must not leave a private library by a slip.
	if item.LibraryID == "" || item.LibraryID != dest.LibraryID {
		return nil, fmt.Errorf("%s is in another library", item.Name)
	}
	info, err := os.Stat(item.Path)
	if err != nil {
		return nil, fmt.Errorf("%s is not on disk", item.Name)
	}
	if !info.IsDir() {
		if filepath.Dir(item.Path) == filepath.Clean(dest.Path) {
			return nil, nil
		}
		moves, err := store.MoveWithSidecars(item.Path, dest.Path)
		return moves, explainMove(err)
	}
	return moveFolder(item.Path, dest.Path)
}

// moveFolder moves a whole folder into dest, refusing to move a folder into
// itself or over anything already there.
func moveFolder(path, dest string) ([]store.Move, error) {
	from := filepath.Clean(path)
	into := filepath.Clean(dest)
	if filepath.Dir(from) == into {
		return nil, nil
	}
	if into == from || strings.HasPrefix(into+string(filepath.Separator), from+string(filepath.Separator)) {
		return nil, fmt.Errorf("%s cannot go inside itself", filepath.Base(from))
	}
	to := filepath.Join(into, filepath.Base(from))
	taken, err := media.MoveNew(from, to)
	if err != nil {
		return nil, explainMove(err)
	}
	if taken {
		return nil, fmt.Errorf("%s is already in %s", filepath.Base(from), filepath.Base(into))
	}
	return []store.Move{{From: from, To: to}}, nil
}

// explainMove names the one failure people meet: another drive.
func explainMove(err error) error {
	if errors.Is(err, syscall.EXDEV) {
		return fmt.Errorf("that folder is on another drive; moving between drives is not offered")
	}
	return err
}
