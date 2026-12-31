package api

import (
	"math/rand/v2"
	"net/http"
	"os"
	"sort"
	"strings"
	"sync"
	"time"

	"lumiere-server/internal/jellyfin"
	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// writeInOrder answers with these items in the order given.
func (h ItemsHandler) writeInOrder(w http.ResponseWriter, ids []string, artists bool) {
	out := []jellyfin.BaseItem{}
	if len(ids) > 0 {
		items, _, err := h.Store.Items(store.Query{IDs: ids, Recursive: true})
		if err != nil {
			h.Log.Error("reading music in order failed", "error", err)
			writeJSON(w, http.StatusInternalServerError, errorBody{"query failed"})
			return
		}
		rank := map[string]int{}
		for i, id := range ids {
			rank[id] = i
		}
		sort.SliceStable(items, func(i, j int) bool { return rank[items[i].ID] < rank[items[j].ID] })
		out = h.wire(items)
		if artists {
			out = h.withArtistCovers(out)
		}
	}
	writeJSON(w, http.StatusOK, jellyfin.ItemsResponse{Items: out, TotalRecordCount: len(out)})
}

// MusicShelf is GET /Lumiere/Music/Shelf?ParentId=&Kind=&Limit=: one row of
// the Music page. The kinds are store.MusicShelves.
func (h ItemsHandler) MusicShelf(w http.ResponseWriter, r *http.Request) {
	get := caseInsensitive(r.URL.Query())
	parent, kind := store.NormalizeID(get("ParentId")), strings.ToLower(get("Kind"))
	limit := atoiOr(get("Limit"), 20)
	if parent == "" || !store.MusicShelves[kind] || limit < 1 || limit > 100 {
		writeJSON(w, http.StatusBadRequest, errorBody{"ParentId, a known Kind and a Limit of 1 to 100"})
		return
	}
	ids, err := h.Store.MusicShelf(parent, kind, time.Now().Format("2006-01-02"), limit)
	if err != nil {
		h.Log.Error("music shelf failed", "kind", kind, "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"query failed"})
		return
	}
	h.writeInOrder(w, ids, false)
}

// MusicRadio is GET /Lumiere/Music/Radio?ParentId=&Seed=|Genre=|Decade=|Station=
// &Exclude=id,id&Limit=: tracks that go with the seed, in playing order.
func (h ItemsHandler) MusicRadio(w http.ResponseWriter, r *http.Request) {
	get := caseInsensitive(r.URL.Query())
	parent := store.NormalizeID(get("ParentId"))
	seed := store.RadioSeed{ID: store.NormalizeID(get("Seed")), Genre: get("Genre"),
		Decade: atoiOr(get("Decade"), 0), Station: strings.ToLower(get("Station"))}
	limit := atoiOr(get("Limit"), 50)
	if parent == "" || seed == (store.RadioSeed{}) || limit < 1 || limit > 200 {
		writeJSON(w, http.StatusBadRequest, errorBody{"ParentId, something to build from, and a Limit of 1 to 200"})
		return
	}
	rnd := rand.New(rand.NewPCG(rand.Uint64(), rand.Uint64()))
	ids, err := h.Store.MusicRadio(parent, seed, normalizeAll(splitList(get("Exclude"))), limit, rnd)
	if err != nil {
		h.Log.Error("music radio failed", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"query failed"})
		return
	}
	h.writeInOrder(w, ids, false)
}

// One song is measured at a time: it is asked for while music plays.
var measuring sync.Mutex

// Loudness is GET /Lumiere/Items/{id}/Loudness: {"Lufs": -9.3}, measured the
// first time and kept. 404 when it can't be told, which is not "0".
func (h ItemsHandler) Loudness(w http.ResponseWriter, r *http.Request) {
	item, err := h.Store.ItemByID(store.NormalizeID(r.PathValue("id")))
	if unread(w, h.Log, err) {
		return
	}
	if err != nil || item.Type != "Audio" || item.Path == "" {
		http.NotFound(w, r)
		return
	}
	info, err := os.Stat(item.Path)
	if err != nil {
		http.NotFound(w, r)
		return
	}
	// A known song doesn't wait for another to be measured.
	lufs, known, err := h.Store.Loudness(item.ID, info.Size())
	if err == nil && !known {
		measuring.Lock()
		defer measuring.Unlock()
		lufs, known, err = h.Store.Loudness(item.ID, info.Size())
	}
	if err == nil && !known {
		ffmpeg := media.FindFFmpeg()
		if ffmpeg == "" || r.Context().Err() != nil {
			http.NotFound(w, r)
			return
		}
		if lufs, err = media.MeasureLoudness(r.Context(), ffmpeg, item.Path); err == nil {
			err = h.Store.SaveLoudness(item.ID, info.Size(), lufs)
		}
	}
	if err != nil {
		h.Log.Warn("loudness not known", "item", item.ID, "error", err)
		http.NotFound(w, r)
		return
	}
	writeJSON(w, http.StatusOK, map[string]float64{"Lufs": lufs})
}
