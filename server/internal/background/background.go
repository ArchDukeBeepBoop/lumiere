// Package background runs the server's own work: everything that is not a
// request — scans, naming passes, backups, the keeper's ticks, the watcher.
//
// net/http recovers a panic in a handler and carries on; a goroutine of our
// own has no such net, and one nil map in the scanner used to end the whole
// process, mid-film, for every device. Every goroutine here starts through Go,
// which logs a panic with its stack and lets the server keep serving.
//
// And they share one shutdown. Sleep returns early once Stop is called, so a
// SIGTERM ends a loop at its next pause rather than leaving it to die
// wherever the process happened to be.
package background

import (
	"context"
	"log/slog"
	"runtime/debug"
	"sync"
	"time"
)

var (
	mu          sync.Mutex
	log         = slog.Default()
	ctx, cancel = context.WithCancel(context.Background())
	panics      int
)

// SetLogger is where panics are reported.
func SetLogger(l *slog.Logger) {
	mu.Lock()
	log = l
	mu.Unlock()
}

// Go runs fn on its own goroutine; a panic in it is logged, not fatal.
func Go(name string, fn func()) {
	go Run(name, fn)
}

// Run is Go without the goroutine: for work already on one of its own.
func Run(name string, fn func()) {
	defer func() {
		if r := recover(); r != nil {
			mu.Lock()
			panics++
			l := log
			mu.Unlock()
			l.Error("background work panicked; the server carries on",
				"work", name, "panic", r, "stack", string(debug.Stack()))
		}
	}()
	fn()
}

// Context is cancelled when the server begins to shut down.
func Context() context.Context { return ctx }

// Stopping reports whether shutdown has begun.
func Stopping() bool { return ctx.Err() != nil }

// Sleep pauses for d, or less if shutdown begins. False means stop.
//
// Every scheduled pass waits here between runs, so it is also where they wait
// for a film to end, or for a pause from the menu: a pass due then starts after.
func Sleep(d time.Duration) bool {
	return rest(d) && WaitWhileWatching()
}

// SleepThroughPause waits for films but not for a pause: for what must not miss a day, the
// backup, and for staying reachable at home.
func SleepThroughPause(d time.Duration) bool {
	return rest(d) && waitWhile(IsWatching)
}

func rest(d time.Duration) bool {
	t := time.NewTimer(d)
	defer t.Stop()
	select {
	case <-t.C:
		return true
	case <-ctx.Done():
		return false
	}
}

// Stop begins shutdown: every Sleep returns false from now on.
func Stop() { cancel() }

// Panics is how many background panics have been survived, for /debug/vars.
func Panics() int {
	mu.Lock()
	defer mu.Unlock()
	return panics
}
