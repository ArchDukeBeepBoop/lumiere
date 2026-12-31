package api

import (
	"context"
	"encoding/json"
	"fmt"
	"math"
	"net/http"
	"path/filepath"
	"time"

	"lumiere-server/internal/media"
	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
	"lumiere-server/internal/subs"
)

// The subtitle queue's work, one episode at a time.

// searchesAtOnce is how many episodes one look at the queue may ask about. The
// day's limit is on downloads; a search that finds nothing costs none.
const searchesAtOnce = 40

// fetched is what came of one. No state: the provider gave no answer, which
// says nothing about the episode, so it goes on waiting.
type fetched struct {
	state, note    string
	spent, refused bool
}

// work goes through `next` until `left` downloads are spent, the provider
// refuses one, or it stops answering. pause is false when it is time to stop.
func (h SubtitleHandler) work(next []store.QueuedSubtitle, left int, fetch func(store.QueuedSubtitle) fetched, pause func() bool) {
	silent := 0
	for _, q := range next {
		got := fetch(q)
		h.Log.Info("subtitles: queue", "item", q.ItemID, "state", got.state, "note", got.note)
		if got.state == "" {
			if silent++; silent == 3 {
				return
			}
		} else {
			silent = 0
			h.Store.FinishQueuedSubtitle(q.ItemID, q.Language, got.state, got.note, got.spent)
		}
		if got.spent {
			left--
		}
		if left <= 0 || got.refused || !pause() {
			return
		}
	}
}

// QueueMissing is POST /Subtitles/Queue/Missing {"Language":"en"}: every episode
// with no subtitle at all, private libraries aside.
func (h SubtitleHandler) QueueMissing(w http.ResponseWriter, r *http.Request) {
	var body struct{ Language string }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<12)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	if body.Language == "" {
		body.Language = "en"
	}
	added, err := h.Store.QueueMissingSubtitles(body.Language)
	if err != nil {
		h.Log.Error("subtitles: could not queue", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not queue"})
		return
	}
	h.Log.Info("subtitles: queued everything with none", "episodes", added, "language", body.Language)
	writeJSON(w, http.StatusOK, map[string]any{"Added": added})
}

// UnqueueMissing is DELETE /Subtitles/Queue/Missing: takes that back.
func (h SubtitleHandler) UnqueueMissing(w http.ResponseWriter, r *http.Request) {
	n, err := h.Store.UnqueueMissingSubtitles()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not change the queue"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Removed": n})
}

// fetchQueued finds, fetches, syncs and files one episode's subtitle.
func (h SubtitleHandler) fetchQueued(client *subs.Client, q store.QueuedSubtitle) fetched {
	item, err := h.Store.ItemByID(q.ItemID)
	if err != nil && !notThere(err) {
		return fetched{note: errUnread.Error()} // asked again
	}
	if err != nil || item.Path == "" {
		return fetched{state: "failed", note: "the episode is gone"}
	}
	ctx, cancel := context.WithTimeout(context.Background(), 5*time.Minute)
	defer cancel()
	found, err := client.Search(ctx, h.queryFor(item, q.Language))
	if err != nil {
		return fetched{note: "search: " + err.Error()}
	}
	best, ok := subs.Best(found)
	if !ok {
		return fetched{state: "failed", note: "nothing but machine translations, or nothing at all"}
	}
	text, extension, err := client.Download(ctx, best.FileID)
	if err != nil {
		return fetched{state: "failed", note: "download: " + err.Error(), refused: true}
	}
	path := store.ExternalSubtitlePath(item.Path, q.Language, extension)
	if err := safefs.WriteFile(filepath.Dir(item.Path), path, text, 0o644); err != nil {
		return fetched{state: "failed", note: "could not save beside the video", spent: true}
	}

	// Synced where it can be, and the file itself corrected: a queued
	// subtitle is read by every player, not only the one that measured it.
	note := "saved; timing unchecked"
	if ffmpeg := media.FindFFmpeg(); ffmpeg != "" {
		offset, confidence, err := subs.Sync(ctx, ffmpeg, item.Path, path, 0, subs.MaxShift)
		switch {
		case err != nil:
			note = "saved; could not check timing"
		case confidence < subs.MinConfidence:
			note = fmt.Sprintf("saved; timing unsure (%.0f%%), left as is", confidence*100)
		case math.Abs(offset) < 0.3:
			note = "saved; already in time"
		default:
			if shifted, err := subs.Shift(text, extension, offset); err == nil &&
				safefs.WriteFile(filepath.Dir(item.Path), path, shifted, 0o644) == nil {
				note = fmt.Sprintf("saved; shifted %+.1f s to the audio", offset)
			}
		}
	}
	if _, err := h.Store.AddExternalSubtitle(item.ID, path, q.Language, "OpenSubtitles"); err != nil {
		return fetched{state: "failed", note: "could not record the subtitle", spent: true}
	}
	return fetched{state: "done", note: note, spent: true}
}
