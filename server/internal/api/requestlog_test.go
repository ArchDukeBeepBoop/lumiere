package api

import (
	"bytes"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"
)

func TestRouteShapesNameTheHandlerAndNothingInTheLibrary(t *testing.T) {
	for path, want := range map[string]string{
		"/Items/806e562a56c57c8edb9ff81f5cada6d0/Similar":                                                  "/Items/{id}/Similar",
		"/Items/806e562a56c57c8edb9ff81f5cada6d0/Images/Backdrop/2":                                        "/Items/{id}/Images/{kind}/{n}",
		"/Users/0b1c2d3e-4f50-6172-8394-a5b6c7d8e9f0/Items/806e562a56c57c8edb9ff81f5cada6d0":               "/Users/{id}/Items/{id}",
		"/Videos/806e562a56c57c8edb9ff81f5cada6d0/806e562a56c57c8edb9ff81f5cada6d0/Subtitles/3/Stream.srt": "/Videos/{id}/{id}/Subtitles/{n}/{file}",
		"/MusicGenres": "/MusicGenres",
	} {
		if got := RouteShape(path); got != want {
			t.Errorf("%s → %s, want %s", path, got, want)
		}
	}
}

func TestASlowRequestIsAWarningWithAnIDAndAStreamIsNot(t *testing.T) {
	var out bytes.Buffer
	log := slog.New(slog.NewTextHandler(&out, nil))
	slow := RequestLog(log, http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		time.Sleep(SlowRequest + 50*time.Millisecond)
	}))
	rec := httptest.NewRecorder()
	slow.ServeHTTP(rec, httptest.NewRequest("GET", "/Items/806e562a56c57c8edb9ff81f5cada6d0/Similar", nil))
	id := rec.Header().Get("X-Request-Id")
	line := out.String()
	if id == "" || !strings.Contains(line, "level=WARN") || !strings.Contains(line, "id="+id) ||
		!strings.Contains(line, "route=/Items/{id}/Similar") {
		t.Errorf("want a WARN naming the route and the id the client was given (%q): %s", id, line)
	}

	out.Reset()
	slow.ServeHTTP(httptest.NewRecorder(), httptest.NewRequest("GET", "/Videos/806e562a56c57c8edb9ff81f5cada6d0/stream", nil))
	if strings.Contains(out.String(), "WARN") {
		t.Errorf("a stream is long by design, not slow: %s", out.String())
	}
}
