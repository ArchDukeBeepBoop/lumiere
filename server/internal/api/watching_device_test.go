package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"lumiere-server/internal/background"
	"lumiere-server/internal/store"
)

// The menu asks before the server is stopped while someone watches, so it has to be told who.
func TestAPlaybackReportSaysWhichDeviceWatches(t *testing.T) {
	db, err := store.Open(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	h := WatchHandler{Store: db, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	report := func(stopped bool, header string) {
		r := httptest.NewRequest(http.MethodPost, "/Sessions/Playing", strings.NewReader(`{"ItemId":"0123456789abcdef0123456789abcdef","PositionTicks":1}`))
		r.Header.Set("Authorization", header)
		h.Playing(stopped)(httptest.NewRecorder(), r)
	}
	tv := `MediaBrowser Client="Lumiere TV", Device="Living Room", DeviceId="tv-1", Version="1"`
	report(false, tv)
	report(false, tv)
	if got := background.Current().Watching; len(got) != 1 || got[0].Device != "Living Room" {
		t.Fatalf("watching: %+v", got)
	}
	report(true, tv)
	if got := background.Current().Watching; len(got) != 0 {
		t.Fatalf("still watching after the stop: %+v", got)
	}
}
