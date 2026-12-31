package api

import (
	"encoding/json"
	"lumiere-server/internal/background"
	"net/http"
	"strconv"
	"time"

	"lumiere-server/internal/store"
	"lumiere-server/internal/subs"
)

// The subtitle queue's routes and its worker. See store/subqueue.go.

// defaultDailyLimit is what OpenSubtitles allows an API key with no account
// login: a handful a day. The owner can set their own in Settings.
const defaultDailyLimit = 5

const metaDailyLimit = "subtitle_daily_limit"

// Queue is POST /Shows/{seriesId}/Subtitles/Queue {"Language":"en","SeasonId":"…"}
// — "" for every season. Answers how many episodes were added.
func (h SubtitleHandler) Queue(w http.ResponseWriter, r *http.Request) {
	var body struct{ Language, SeasonId string }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<12)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	if body.Language == "" {
		body.Language = "en"
	}
	added, err := h.Store.QueueSubtitles(store.NormalizeID(r.PathValue("seriesId")),
		store.NormalizeID(body.SeasonId), body.Language)
	if err != nil {
		h.Log.Error("subtitles: could not queue", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not queue"})
		return
	}
	h.Log.Info("subtitles: queued", "episodes", added, "language", body.Language)
	writeJSON(w, http.StatusOK, map[string]any{"Added": added})
}

// QueueStatus is GET /Subtitles/Queue[?Room=private]: the whole queue in numbers, and one
// room's shows by name.
func (h SubtitleHandler) QueueStatus(w http.ResponseWriter, r *http.Request) {
	c, err := h.Store.SubtitleQueueStatus()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the queue"})
		return
	}
	shows, err := h.Store.SubtitleQueueByShow(inRoom(r))
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the queue"})
		return
	}
	byShow := make([]map[string]any, 0, len(shows))
	for _, q := range shows {
		byShow = append(byShow, map[string]any{
			"Series": q.Series, "Waiting": q.Waiting, "Done": q.Done, "Failed": q.Failed,
		})
	}
	writeJSON(w, http.StatusOK, map[string]any{
		"Waiting": c.Waiting, "Done": c.Done, "Failed": c.Failed,
		"DoneToday": c.DoneToday, "Bulk": c.Bulk, "DailyLimit": h.dailyLimit(), "Shows": byShow,
	})
}

// RetryFailed is POST /Subtitles/Queue/Retry — everything not found goes back
// in the queue.
func (h SubtitleHandler) RetryFailed(w http.ResponseWriter, r *http.Request) {
	n, err := h.Store.RetryFailedSubtitles()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not retry"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Retried": n})
}

// SetDailyLimit is POST /Subtitles/Queue/Limit {"DailyLimit": 5}.
func (h SubtitleHandler) SetDailyLimit(w http.ResponseWriter, r *http.Request) {
	var body struct{ DailyLimit int }
	if err := json.NewDecoder(http.MaxBytesReader(w, r.Body, 1<<10)).Decode(&body); err != nil ||
		body.DailyLimit < 1 || body.DailyLimit > 1000 {
		writeJSON(w, http.StatusBadRequest, errorBody{"a limit from 1 to 1000"})
		return
	}
	if h.Store.SetMeta(metaDailyLimit, strconv.Itoa(body.DailyLimit)) != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not save"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

func (h SubtitleHandler) dailyLimit() int {
	v, err := h.Store.Meta(metaDailyLimit)
	if err != nil {
		return 0 // a lower limit may have been chosen
	}
	if n, err := strconv.Atoi(v); err == nil && n > 0 {
		return n
	}
	return defaultDailyLimit
}

// runQueue fetches what the day allows, then waits. Every half hour it looks
// again: a new day, a raised limit or a newly queued season all start it.
func (h SubtitleHandler) runQueue() {
	for {
		h.drainQueue()
		if !background.Sleep(30 * time.Minute) {
			return
		}
	}
}

func (h SubtitleHandler) drainQueue() {
	// Fetching writes beside the video and syncing reads its audio: drive
	// work, so it waits for use. See background.InUse.
	if !background.InUse() {
		return
	}
	key := subs.ReadKey(h.DataDir)
	if key == "" {
		return
	}
	h.retryWeekly()
	status, err := h.Store.SubtitleQueueStatus()
	if err != nil || status.Waiting == 0 {
		return
	}
	left := h.dailyLimit() - status.DoneToday
	if left <= 0 {
		return
	}
	next, err := h.Store.NextQueuedSubtitles(searchesAtOnce)
	if err != nil {
		return
	}
	defer background.Working("Fetching subtitles")()
	client := subs.New(key)
	h.work(next, left, func(q store.QueuedSubtitle) fetched { return h.fetchQueued(client, q) }, func() bool {
		return client.Remaining != 0 && background.Sleep(time.Second)
	})
}

// queryFor is what to ask the provider for one item.
func (h SubtitleHandler) queryFor(item store.Item, language string) subs.Query {
	query := subs.Query{
		Language: language, Filename: item.Path,
		Title: item.Name, Year: deref(item.ProductionYear),
	}
	// A series' episode searches by its show, its season and its number:
	// the episode's own name is a translation away from whatever the
	// provider calls it, and the numbers are not.
	if item.SeriesID != "" {
		query.Title = item.SeriesName
		query.Season = deref(item.ParentIndexNumber)
		query.Episode = deref(item.IndexNumber)
		query.TmdbID = h.providerID(item.SeriesID)
	} else {
		query.TmdbID = h.providerID(item.ID)
	}
	return query
}

const metaLastRetry = "subtitle_last_retry"

// retryWeekly puts what was not found back in the queue once a week. A
// subtitle missing today is often uploaded within days of an episode airing,
// and asking again costs a search, not a download.
func (h SubtitleHandler) retryWeekly() {
	last, _ := h.Store.Meta(metaLastRetry)
	if when, err := time.Parse(time.RFC3339, last); err == nil && time.Since(when) < 7*24*time.Hour {
		return
	}
	if n, err := h.Store.RetryFailedSubtitles(); err == nil && n > 0 {
		h.Log.Info("subtitles: weekly retry of what was not found", "episodes", n)
	}
	h.Store.SetMeta(metaLastRetry, time.Now().UTC().Format(time.RFC3339))
}
