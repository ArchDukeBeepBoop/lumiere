package background

import (
	"testing"
	"time"
)

func TestTheDriveRestsUntilLumiereIsUsed(t *testing.T) {
	clock := time.Date(2026, 11, 12, 20, 0, 0, 0, time.UTC)
	now = func() time.Time { return clock }
	defer func() { now = time.Now; lastUse.Store(0); SetAlwaysWorks(false) }()
	lastUse.Store(0)

	if InUse() {
		t.Error("regression: nothing has asked for anything, yet drive work may run")
	}
	Used()
	if !InUse() {
		t.Error("a request just now is use")
	}
	clock = clock.Add(InUseWindow - time.Second)
	if !InUse() {
		t.Error("still within the window")
	}
	clock = clock.Add(2 * time.Second)
	if InUse() {
		t.Error("a quarter of an hour without a request is rest")
	}
	SetAlwaysWorks(true)
	if !InUse() {
		t.Error("with resting turned off, drive work always runs")
	}
}
