package background

import (
	"context"
	"encoding/json"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

// atTime sets the clock, and forgets who was watching.
func atTime(t *testing.T) *time.Time {
	t.Helper()
	ctx, cancel = context.WithCancel(context.Background())
	clock := time.Date(2026, 12, 28, 12, 0, 0, 0, time.UTC)
	now = func() time.Time { return clock }
	nowMu.Lock()
	viewers, working = map[string]viewing{}, map[string]int{}
	nowMu.Unlock()
	t.Cleanup(func() {
		now = time.Now
		pauseMu.Lock()
		pauseFile, pauseUntil = "", time.Time{}
		pauseMu.Unlock()
	})
	return &clock
}

func pauseFor(t *testing.T, until time.Time) string {
	t.Helper()
	path := filepath.Join(t.TempDir(), "pause.json")
	raw, _ := json.Marshal(map[string]time.Time{"Until": until})
	if err := os.WriteFile(path, raw, 0o600); err != nil {
		t.Fatal(err)
	}
	pauseMu.Lock()
	pauseFile, pauseLooked = path, time.Time{}
	pauseMu.Unlock()
	return path
}

func TestTheMenuIsToldWhichDevicesWatch(t *testing.T) {
	clock := atTime(t)
	PlayingOn("tv", "Living Room")
	*clock = clock.Add(time.Minute)
	PlayingOn("tv", "Living Room")
	PlayingOn("phone", "Phone")
	got := Current().Watching
	if len(got) != 2 || got[0].Device != "Living Room" || !got[0].Since.Equal(clock.Add(-time.Minute)) {
		t.Fatalf("watching %+v; the TV has been for a minute and is one device", got)
	}
	StoppedOn("phone")
	if got := Current().Watching; len(got) != 1 {
		t.Fatalf("watching %+v after the phone stopped", got)
	}
	*clock = clock.Add(WatchingWindow)
	if got := Current().Watching; len(got) != 0 {
		t.Fatalf("a device that went without a word is still watching: %+v", got)
	}
}

func TestWorkIsNamedUntilAllOfItIsDone(t *testing.T) {
	atTime(t)
	first, second := Working("Scanning"), Working("Scanning")
	first()
	first() // twice is once
	if got := Current().Working; len(got) != 1 {
		t.Fatalf("working on %v with one still going", got)
	}
	second()
	if got := Current().Working; len(got) != 0 {
		t.Fatalf("working on %v when all is done", got)
	}
}

func TestTheStateIsWrittenOnlyWhenItChanges(t *testing.T) {
	atTime(t)
	path := filepath.Join(t.TempDir(), "now.json")
	written := writeNow(path, nil)
	if err := os.Remove(path); err != nil {
		t.Fatal(err)
	}
	written = writeNow(path, written)
	if _, err := os.Stat(path); err == nil {
		t.Fatal("the same state was written again")
	}
	PlayingOn("tv", "Living Room")
	writeNow(path, written)
	raw, err := os.ReadFile(path)
	if err != nil || !strings.Contains(string(raw), "Living Room") {
		t.Fatalf("a change was not written: %v", err)
	}
	if info, _ := os.Stat(path); info.Mode().Perm() != 0o600 {
		t.Fatalf("others can read it: %v", info.Mode())
	}
}

func TestAPauseHoldsTheServersOwnWorkButNotTheBackup(t *testing.T) {
	clock := atTime(t)
	SetAlwaysWorks(true)
	defer SetAlwaysWorks(false)
	defer func(d time.Duration) { WatchingRecheck = d }(WatchingRecheck)
	WatchingRecheck = time.Millisecond
	path := pauseFor(t, clock.Add(time.Hour))
	if !Paused() || InUse() {
		t.Fatal("drive work goes on through a pause")
	}
	if !SleepThroughPause(time.Millisecond) {
		t.Fatal("the backup gave up")
	}
	done := make(chan bool, 1)
	go func() { done <- Sleep(time.Millisecond) }()
	select {
	case <-done:
		t.Fatal("a pass ran during the pause")
	case <-time.After(50 * time.Millisecond):
	}
	cancel()
	<-done
	*clock = clock.Add(time.Hour + time.Second)
	if Paused() {
		t.Fatal("the pause did not end by itself")
	}
	*clock = clock.Add(-time.Hour)
	os.Remove(path)
	pauseMu.Lock()
	pauseLooked = time.Time{}
	pauseMu.Unlock()
	if Paused() {
		t.Fatal("taking the file away did not end the pause")
	}
}

// No answer is not a yes: a file of nonsense, or one asking for a year, stops nothing.
func TestAPauseThatMakesNoSenseIsNone(t *testing.T) {
	clock := atTime(t)
	path := pauseFor(t, clock.AddDate(1, 0, 0))
	if Paused() {
		t.Fatal("paused for a year")
	}
	os.WriteFile(path, []byte("{"), 0o600)
	pauseMu.Lock()
	pauseLooked = time.Time{}
	pauseMu.Unlock()
	if Paused() {
		t.Fatal("paused by nonsense")
	}
}
