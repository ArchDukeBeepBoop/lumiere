package api

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"strings"
	"sync"
	"time"

	"lumiere-server/internal/store"
)

// factsFor is how long an answer stands. Working it out reads every file's
// languages, about two seconds, and nothing in it changes by the minute.
const factsFor = 20 * time.Minute

type factsCache struct {
	mu     sync.Mutex
	held   store.Facts
	body   []byte
	tag    string
	at     time.Time
	change int64
}

func (c *factsCache) forget() {
	c.mu.Lock()
	c.held, c.body = store.Facts{}, nil
	c.mu.Unlock()
}

// Facts is GET /Lumiere/Facts: what every title can be filtered and ordered by
// (level 23). It answers 304 to a client that already holds this version.
func (h *StandingsHandler) Facts(w http.ResponseWriter, r *http.Request) {
	h.facts.mu.Lock()
	defer h.facts.mu.Unlock()
	c := &h.facts
	facts, err := c.read(h.Store)
	if unread(w, h.Log, err) {
		return
	}
	if c.body == nil {
		body, err := json.Marshal(facts)
		if err != nil {
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
			return
		}
		sum := sha256.Sum256(body)
		c.body, c.tag = body, `"`+hex.EncodeToString(sum[:8])+`"`
	}
	w.Header().Set("ETag", c.tag)
	if sameVersion(r.Header.Get("If-None-Match"), c.tag) {
		w.WriteHeader(http.StatusNotModified)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Write(c.body)
}

// sameVersion says whether a client already holds this version. The quotes do
// not count: apps before 1.7 sent the tag back without them, so none was ever
// told "unchanged", and each wrote 60,000 rows again every half hour.
func sameVersion(asked, tag string) bool {
	plain := func(s string) string { return strings.Trim(strings.TrimPrefix(strings.TrimSpace(s), "W/"), `"`) }
	for one := range strings.SplitSeq(asked, ",") {
		if one = plain(one); one != "" && one == plain(tag) {
			return true
		}
	}
	return false
}
