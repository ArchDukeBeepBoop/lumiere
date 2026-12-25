package api

import (
	"io"
	"log/slog"
	"path/filepath"
	"strconv"
	"testing"

	"lumiere-server/internal/store"
)

func subtitleQueue(t *testing.T, n int) (SubtitleHandler, []store.QueuedSubtitle) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i < n; i++ {
		s.DB.Exec(`INSERT INTO subtitle_queue (item_id, language, added_at) VALUES (?, 'en', '1')`, strconv.Itoa(i))
	}
	next, _ := s.NextQueuedSubtitles(n)
	return SubtitleHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, next
}

// regression: what the provider lacked stopped the day's queue with nothing fetched.
func TestRegressionTheQueueGoesOnPastWhatIsNotThere(t *testing.T) {
	h, next := subtitleQueue(t, 8)
	asked := 0
	h.work(next, 2, func(store.QueuedSubtitle) fetched {
		if asked++; asked <= 4 {
			return fetched{state: "failed", note: "nothing"}
		}
		return fetched{state: "done", spent: true}
	}, func() bool { return true })
	if c, _ := h.Store.SubtitleQueueStatus(); c.Done != 2 || c.Failed != 4 || c.Waiting != 2 || c.DoneToday != 2 {
		t.Errorf("%+v", c)
	}
}

func TestASilentProviderWritesNothingOff(t *testing.T) {
	h, next := subtitleQueue(t, 8)
	asked := 0
	h.work(next, 5, func(store.QueuedSubtitle) fetched { asked++; return fetched{note: "timeout"} }, func() bool { return true })
	if c, _ := h.Store.SubtitleQueueStatus(); asked != 3 || c.Waiting != 8 || c.Failed != 0 {
		t.Errorf("asked %d, %+v", asked, c)
	}
}
