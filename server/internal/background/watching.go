package background

import (
	"sync"
	"syscall"
	"time"
)

// Watching: whether someone is playing something, so the server's own work
// can wait. The player comes first — the Director's rule, 2026-12-01 — and a
// metadata pass, a frame grab or a folder walk is never worth a dropped frame.
//
// Known from the playback reports every client already sends: a start or a
// progress report marks the title as playing, a stop clears it. A client that
// vanishes without a stop is let go after WatchingWindow without a report.
var (
	watchMu  sync.Mutex
	watching = map[string]time.Time{}
)

// WatchingWindow outlasts the gap between progress reports (the app sends one
// every ten seconds or so) and a pause, without holding the server's work for
// ever after a client that crashed mid-film.
const WatchingWindow = 2 * time.Minute

// WatchingRecheck is how often held work looks again.
var WatchingRecheck = 15 * time.Second

// Playing records a start or progress report for one title.
func Playing(item string) {
	watchMu.Lock()
	defer watchMu.Unlock()
	watching[item] = now()
}

// Stopped records that one title stopped playing.
func Stopped(item string) {
	watchMu.Lock()
	defer watchMu.Unlock()
	delete(watching, item)
}

// IsWatching says whether anything has played within WatchingWindow.
func IsWatching() bool {
	watchMu.Lock()
	defer watchMu.Unlock()
	for item, at := range watching {
		if now().Sub(at) < WatchingWindow {
			return true
		}
		delete(watching, item)
	}
	return false
}

// WaitWhileWatching holds until nothing plays and nothing is paused. False if the
// server is shutting down first.
func WaitWhileWatching() bool {
	return waitWhile(func() bool { return IsWatching() || Paused() })
}

func waitWhile(held func() bool) bool {
	for held() {
		t := time.NewTimer(WatchingRecheck)
		select {
		case <-t.C:
		case <-ctx.Done():
			t.Stop()
			return false
		}
	}
	return true
}

// LowerPriority runs the whole server below the apps people are looking at:
// a niceness of 10, inherited by every ffmpeg and ffprobe it starts. The
// player on this Mac decodes in software and draws on its main thread, so
// CPU the server takes is CPU the film loses. Requests still answer — they
// are short and mostly disk — only now the player is served first.
func LowerPriority() error {
	return syscall.Setpriority(syscall.PRIO_PROCESS, 0, 10)
}
