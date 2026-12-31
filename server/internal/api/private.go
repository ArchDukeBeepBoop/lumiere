package api

import (
	"encoding/json"
	"net/http"
	"strings"

	"lumiere-server/internal/background"
	"lumiere-server/internal/logsafe"
	"lumiere-server/internal/store"
)

// PrivateHandler holds the apps' own privacy settings: which libraries are
// private, so the phone and TV keep them out of sight without being told twice,
// and which the naming pass does not look up on the movie database.
type PrivateHandler struct {
	Store *store.Store
	// Changed follows a change to which libraries are private, in the background.
	Changed func()
}

// PrivateLibraries is GET /Lumiere/Private: {"Libraries": [...]}.
func (h PrivateHandler) PrivateLibraries(w http.ResponseWriter, r *http.Request) {
	raw, err := h.Store.Meta(store.MetaPrivateLibraries)
	if err != nil {
		// Never an empty list: a phone or TV told that nothing is private shows it all.
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the private libraries"})
		return
	}
	list := splitList(raw)
	if list == nil {
		list = []string{}
	}
	writeJSON(w, http.StatusOK, map[string][]string{"Libraries": list})
}

// SetPrivateLibraries is POST /Lumiere/Private {"Libraries": [...]}.
func (h PrivateHandler) SetPrivateLibraries(w http.ResponseWriter, r *http.Request) {
	h.saveList(w, r, store.MetaPrivateLibraries)
}

// SkipLookups is POST /Lumiere/Metadata/Skip {"Libraries": [...]}: libraries
// the naming pass does not look up on the movie database.
func (h PrivateHandler) SkipLookups(w http.ResponseWriter, r *http.Request) {
	h.saveList(w, r, store.MetaLookupSkipped)
}

func (h PrivateHandler) saveList(w http.ResponseWriter, r *http.Request, key string) {
	var body struct{ Libraries []string }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 64<<10)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"expected {\"Libraries\": [...]}"})
		return
	}
	// The Mac sends its list at every start, mostly the one that is here.
	before, err := h.Store.Meta(key)
	list := strings.Join(body.Libraries, ",")
	if err != nil || before != list {
		if err := h.Store.SetMeta(key, list); err != nil {
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not save"})
			return
		}
		if key == store.MetaPrivateLibraries {
			HidePrivate(h.Store)
			if h.Changed != nil {
				background.Go("rooms changed", h.Changed)
			}
		}
	}
	w.WriteHeader(http.StatusNoContent)
}

// HidePrivate tells the log which folders and library names to keep out. Where they cannot
// be read, no path is written at all until they can.
func HidePrivate(db *store.Store) {
	roots, err := db.PrivateRoots()
	names, nameErr := db.PrivateLibraryNames()
	if err != nil || nameErr != nil {
		logsafe.HideEveryPath()
		return
	}
	logsafe.SetPrivateRoots(roots)
	logsafe.SetPrivateNames(names)
}

// inRoom is whether a request asks for the private room's own answer. Without it a list is
// the main room's.
func inRoom(r *http.Request) bool {
	q := r.URL.Query()
	return q.Get("Room") == "private" || q.Get("private") == "1"
}
