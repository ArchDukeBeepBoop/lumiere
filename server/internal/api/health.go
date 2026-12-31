package api

import (
	"encoding/json"
	"errors"
	"io"
	"time"

	"log/slog"
	"lumiere-server/internal/scanner"
	"net/http"

	"lumiere-server/internal/store"
)

// HealthHandler is GET /Library/Health: what is wrong with the library, by
// kind, with a few examples of each. The fixes are the existing passes —
// POST /Library/Refresh and POST /Metadata/Run — so this only has to look.
type HealthHandler struct {
	Store *store.Store
	Log   *slog.Logger
}

// Room=private or Room=main counts and names one room's alone. Without it both are given, each
// example with its library: an app from before this chose for itself. Kind=… is one kind with
// everything it found.
func (h HealthHandler) Report(w http.ResponseWriter, r *http.Request) {
	room := healthRoom(r)
	issues, err := h.Store.HealthFor(store.HealthAsk{Kind: r.URL.Query().Get("Kind"), Room: room})
	if err != nil {
		h.Log.Error("health: could not read the library", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
		return
	}
	h.Store.AttachSince(issues, room)
	writeJSON(w, http.StatusOK, map[string]any{"Issues": issues})
}

func healthRoom(r *http.Request) *bool {
	switch room := r.URL.Query().Get("Room"); room {
	case "private", "main":
		private := room == "private"
		return &private
	}
	return nil
}

// Ignored is GET /Library/Health/Ignored?Room=… — what is left alone in that room, to be
// brought back one by one.
func (h HealthHandler) Ignored(w http.ResponseWriter, r *http.Request) {
	private := r.URL.Query().Get("Room") == "private"
	found, err := h.Store.IgnoredHealth(&private)
	if err != nil {
		h.Log.Error("health: could not read what is ignored", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read what is ignored"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Ignored": found})
}

// healthKeys names findings of one kind.
type healthKeys struct {
	Kind, Key string
	Keys      []string
}

func (h HealthHandler) keys(w http.ResponseWriter, r *http.Request) (k healthKeys, err error) {
	err = json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<20)).Decode(&k)
	if k.Key != "" {
		k.Keys = append(k.Keys, k.Key)
	}
	return k, err
}

// Dismiss is POST /Library/Health/Dismiss {"Kind": "...", "Keys": ["..."]} —
// leave these findings alone from now on. The key "*" is the whole kind.
func (h HealthHandler) Dismiss(w http.ResponseWriter, r *http.Request) {
	body, err := h.keys(w, r)
	if err != nil || body.Kind == "" || len(body.Keys) == 0 {
		writeJSON(w, http.StatusBadRequest, errorBody{"a kind and a key"})
		return
	}
	if err := h.Store.DismissHealth(body.Kind, body.Keys...); err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not save"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// Restore is POST /Library/Health/Restore {"Kind": "...", "Keys": ["..."]} — bring ignored
// findings back. With no body at all, every one.
func (h HealthHandler) Restore(w http.ResponseWriter, r *http.Request) {
	body, err := h.keys(w, r)
	if err != nil && !errors.Is(err, io.EOF) || err == nil && (body.Kind == "" || len(body.Keys) == 0) {
		writeJSON(w, http.StatusBadRequest, errorBody{"a kind and its keys, or nothing"})
		return
	}
	n, err := h.Store.RestoreHealth(body.Kind, body.Keys...)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not restore"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Restored": n})
}

// Register adds the health routes.
func (h HealthHandler) Register(mux *http.ServeMux) {
	mux.HandleFunc("GET /Library/Health", h.Report)
	mux.HandleFunc("GET /Library/Health/Ignored", h.Ignored)
	mux.HandleFunc("POST /Library/Health/Dismiss", h.Dismiss)
	mux.HandleFunc("POST /Library/Health/Restore", h.Restore)
	mux.HandleFunc("POST /Library/Health/MoveMisfiled", h.MoveMisfiled)
	mux.HandleFunc("POST /Library/Health/UndoMove", h.UndoMove)
	mux.HandleFunc("POST /Lumiere/Items/Move", h.MoveItems)
	mux.HandleFunc("POST /Lumiere/Items/Followed", h.Followed)
	mux.HandleFunc("POST /Library/Repairs/UndoSeating", h.UndoSeating)
	mux.HandleFunc("POST /Library/Health/FileTitles", h.FileTitles)
	mux.HandleFunc("POST /Library/Health/FileTitles/Undo", h.FileTitlesUndo)
}

// UndoSeating is POST /Library/Repairs/UndoSeating — puts back every episode
// the seating repair moved into a season, and removes the seasons it made.
// The way back from that one repair without restoring the whole database.
func (h HealthHandler) UndoSeating(w http.ResponseWriter, r *http.Request) {
	n, err := scanner.UndoSeating(h.Store.DB)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{err.Error()})
		return
	}
	h.Store.SetMeta(store.MetaRepairedAt, time.Now().UTC().Format(time.RFC3339))
	h.Log.Info("repair undone: seating", "episodes", n)
	writeJSON(w, http.StatusOK, map[string]any{"Restored": n})
}
