package api

import (
	"context"
	"crypto/rand"
	"encoding/hex"
	"expvar"
	"log/slog"
	"net/http"
	"regexp"
	"strings"
	"time"
)

// RequestLog writes one line per request — id, method, path, route, status,
// milliseconds — and keeps per-route counts for /debug/vars.
//
// The id goes back to the client as X-Request-Id, so a failure on the
// television and a line in this log can be matched. A request over
// SlowRequest is logged at Warn, under its route shape rather than its path:
// "/Items/{id}/Similar" says which handler was slow and names nothing in the
// library. Streams and the change feed are long by design and are never slow.
func RequestLog(log *slog.Logger, next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		started := time.Now()
		id := newRequestID()
		w.Header().Set("X-Request-Id", id)
		rec := &statusRecorder{ResponseWriter: w, status: http.StatusOK}
		next.ServeHTTP(rec, r)
		took := time.Since(started)
		route := RouteShape(r.URL.Path)
		routeStats.Add(route, 1)
		routeMillis.Add(route, took.Milliseconds())
		// Lumiere's liveness poll, every five seconds, is not worth a line.
		if (r.URL.Path == "/System/Info/Public" || r.URL.Path == "/health/live") && rec.status < 300 {
			return
		}
		level, msg := slog.LevelInfo, "request"
		if took > SlowRequest && !longByDesign(route) {
			level, msg = slog.LevelWarn, "slow request"
			slowRequests.Add(route, 1)
		}
		log.Log(context.Background(), level, msg, "id", id, "method", r.Method, "path", r.URL.Path,
			"route", route, "status", rec.status, "ms", took.Milliseconds())
	})
}

// SlowRequest is the line between a request and a slow one.
const SlowRequest = 500 * time.Millisecond

var (
	routeStats   = expvar.NewMap("requests")
	routeMillis  = expvar.NewMap("request_ms")
	slowRequests = expvar.NewMap("slow_requests")
)

var (
	hexID   = regexp.MustCompile(`^[0-9a-fA-F]{32}$|^[0-9a-fA-F-]{36}$`)
	number  = regexp.MustCompile(`^[0-9]+$`)
	imgKind = map[string]bool{"Primary": true, "Backdrop": true, "Thumb": true, "Logo": true, "Banner": true, "Art": true, "Disc": true}
)

// RouteShape is a path with its ids, numbers and file names taken out. Pure.
func RouteShape(path string) string {
	parts := strings.Split(path, "/")
	for i, p := range parts {
		switch {
		case hexID.MatchString(p):
			parts[i] = "{id}"
		case number.MatchString(p):
			parts[i] = "{n}"
		case imgKind[p] && i > 0 && parts[i-1] == "Images":
			parts[i] = "{kind}"
		case i == len(parts)-1 && i > 0 && parts[i-1] != "" && strings.Contains(p, ".") &&
			strings.EqualFold(parts[max(i-2, 0)], "Subtitles"):
			parts[i] = "{file}"
		}
	}
	return strings.Join(parts, "/")
}

// longByDesign: a film streams for two hours, and the change feed is held
// open until something changes.
func longByDesign(route string) bool {
	return strings.HasSuffix(route, "/stream") || strings.HasSuffix(route, "/universal") ||
		strings.Contains(route, "/Subtitles/") || route == "/Lumiere/Changes" ||
		strings.HasPrefix(route, "/Lumiere/Continue")
}

func newRequestID() string {
	var b [6]byte
	rand.Read(b[:])
	return hex.EncodeToString(b[:])
}

type statusRecorder struct {
	http.ResponseWriter
	status int
}

func (r *statusRecorder) WriteHeader(code int) {
	r.status = code
	r.ResponseWriter.WriteHeader(code)
}

// Flush and Unwrap keep streaming and http.ResponseController working
// through the recorder.
func (r *statusRecorder) Flush() {
	if f, ok := r.ResponseWriter.(http.Flusher); ok {
		f.Flush()
	}
}

func (r *statusRecorder) Unwrap() http.ResponseWriter { return r.ResponseWriter }
