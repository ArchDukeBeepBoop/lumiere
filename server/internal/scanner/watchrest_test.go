package scanner

import (
	"log/slog"
	"testing"

	"lumiere-server/internal/background"
)

// regression: the drive was walked every 45 seconds with nothing using Lumiere.
//
// Plugged in at login, the server stat-ed all 7,794 folders of the library on
// every tick whether or not any app was open. Resting, the watcher does not
// so much as ask where the library is.
func TestTheWatcherLeavesTheDriveAloneWhileNothingUsesLumiere(t *testing.T) {
	looked := 0
	w := &Watcher{
		Roots: func() ([]Root, error) { looked++; return []Root{{Path: t.TempDir()}}, nil },
		Log:   slog.Default(),
	}
	background.Forget()
	var st watchState
	w.step(&st)
	if looked != 0 {
		t.Fatalf("the drive was looked at %d time(s) with nothing using Lumiere", looked)
	}
	background.Used()
	w.step(&st)
	if looked != 1 {
		t.Errorf("in use, the watcher should look: looked %d", looked)
	}
}
