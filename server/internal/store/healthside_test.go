package store

import (
	"errors"
	"sync/atomic"
	"testing"
	"time"
)

// regression: the report's checks ran one after another and passed its time
// limit on a busy machine (2026-12-22).
func TestRegressionHealthChecksRunSideBySide(t *testing.T) {
	var now, most atomic.Int32
	asks := []func() (HealthIssue, error){}
	for i := range 9 {
		asks = append(asks, func() (HealthIssue, error) {
			if n := now.Add(1); n > most.Load() {
				most.Store(n)
			}
			time.Sleep(20 * time.Millisecond)
			now.Add(-1)
			return HealthIssue{Count: i}, nil
		})
	}
	out, err := sideBySide(asks)
	if err != nil {
		t.Fatal(err)
	}
	for i, issue := range out {
		if issue.Count != i {
			t.Fatalf("answer %d is out of order: %d", i, issue.Count)
		}
	}
	if most.Load() < 2 || most.Load() > healthAtOnce {
		t.Fatalf("%d at once, want 2 to %d", most.Load(), healthAtOnce)
	}
	failed := errors.New("unreadable")
	asks[4] = func() (HealthIssue, error) { return HealthIssue{}, failed }
	if _, err := sideBySide(asks); !errors.Is(err, failed) {
		t.Fatal("a check that could not be read must fail the report, not count nothing")
	}
}
