package api

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"net/http"
	"sync"
	"time"
)

// factsFor is how long an answer stands. Working it out reads every file's
// languages, about two seconds, and nothing in it changes by the minute.
const factsFor = 20 * time.Minute

type factsCache struct {
	mu     sync.Mutex
	body   []byte
	tag    string
	at     time.Time
	change int64
}

func (c *factsCache) forget() {
	c.mu.Lock()
	c.body = nil
	c.mu.Unlock()
}

// Facts is GET /Lumiere/Facts: what every title can be filtered and ordered by
// (level 23). It answers 304 to a client that already holds this version.
func (h *StandingsHandler) Facts(w http.ResponseWriter, r *http.Request) {
	h.facts.mu.Lock()
	defer h.facts.mu.Unlock()
	c := &h.facts
	if c.body == nil || (time.Since(c.at) > factsFor && h.Store.LatestChange() != c.change) {
		change := h.Store.LatestChange()
		facts, err := h.Store.Facts()
		if err != nil {
			h.Log.Error("facts: could not read the library", "error", err)
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
			return
		}
		body, err := json.Marshal(facts)
		if err != nil {
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the library"})
			return
		}
		sum := sha256.Sum256(body)
		c.body, c.tag, c.at, c.change = body, `"`+hex.EncodeToString(sum[:8])+`"`, time.Now(), change
	}
	w.Header().Set("ETag", c.tag)
	if r.Header.Get("If-None-Match") == c.tag {
		w.WriteHeader(http.StatusNotModified)
		return
	}
	w.Header().Set("Content-Type", "application/json")
	w.Write(c.body)
}
