package background

import (
	"context"
	"syscall"
	"testing"
	"time"
)

// regression: the player went slow while the server ran its own passes. A
// pass due while a film plays now waits for it to stop.
func TestRegressionScheduledWorkWaitsForTheFilm(t *testing.T) {
	// A fresh run: another test shuts the package down to test Stop.
	ctx, cancel = context.WithCancel(context.Background())
	defer func(d time.Duration) { WatchingRecheck = d }(WatchingRecheck)
	WatchingRecheck = 5 * time.Millisecond
	Playing("film")
	go func() { time.Sleep(60 * time.Millisecond); Stopped("film") }()
	start := time.Now()
	if !Sleep(time.Millisecond) {
		t.Fatal("Sleep gave up")
	}
	if waited := time.Since(start); waited < 50*time.Millisecond {
		t.Fatalf("a pass ran %v into the film instead of waiting for it", waited)
	}
	if IsWatching() {
		t.Fatal("still watching after the stop")
	}
}

// A client that vanishes mid-film without a stop does not hold the server's
// work for ever.
func TestWatchingLapsesWithoutReports(t *testing.T) {
	clock := time.Now()
	now = func() time.Time { return clock }
	defer func() { now = time.Now }()
	Playing("crashed")
	if !IsWatching() {
		t.Fatal("a start must count as watching")
	}
	clock = clock.Add(WatchingWindow + time.Second)
	if IsWatching() {
		t.Fatal("a film with no report for longer than the window still held everything")
	}
}

func TestTheServerRunsBelowThePlayer(t *testing.T) {
	if err := LowerPriority(); err != nil {
		t.Fatal(err)
	}
	prio, err := syscall.Getpriority(syscall.PRIO_PROCESS, 0)
	if err != nil {
		t.Fatal(err)
	}
	if prio != 10 && prio != 20-10 {
		t.Fatalf("niceness %d, want 10", prio)
	}
}
