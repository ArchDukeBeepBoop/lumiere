package api

import (
	"database/sql"
	"errors"
	"log/slog"
	"maps"
	"net/http"
	"slices"
	"strings"

	"lumiere-server/internal/store"
)

// unread answers a look-up that failed, and says whether it did. What is not there is left to
// the caller: on a 404 the apps let go of what they kept for that title, a watch report included.
func unread(w http.ResponseWriter, log *slog.Logger, err error) bool {
	if err == nil || notThere(err) {
		return false
	}
	if log != nil {
		log.Error("the library could not be read", "error", err)
	}
	writeJSON(w, http.StatusInternalServerError, errorBody{"the library could not be read"})
	return true
}

// errUnread is that for a batch, which answers for all of its items at once.
var errUnread = errors.New("the library could not be read")

func notThere(err error) bool {
	return errors.Is(err, store.ErrNoItem) || errors.Is(err, store.ErrNoImage) ||
		errors.Is(err, store.ErrNoAccount) || errors.Is(err, sql.ErrNoRows)
}

// asked is what a request asked by, for the log: the names, never the search words or the
// titles after them.
func asked(r *http.Request) string {
	return strings.Join(slices.Sorted(maps.Keys(r.URL.Query())), " ")
}
