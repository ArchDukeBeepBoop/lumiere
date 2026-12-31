package api

import (
	"os"
	"path/filepath"
	"testing"
)

func TestResolveIdentityKeepsItsIDBetweenStarts(t *testing.T) {
	// An id that changed between restarts would make every app treat each
	// launch as a new server and resync from scratch.
	dir := t.TempDir()
	first, err := ResolveIdentity(dir, "127.0.0.1:8098")
	if err != nil {
		t.Fatal(err)
	}
	if len(first.ServerID) != 32 {
		t.Fatalf("id %q is not 32 hex characters", first.ServerID)
	}
	second, err := ResolveIdentity(dir, "127.0.0.1:8098")
	if err != nil {
		t.Fatal(err)
	}
	if first.ServerID != second.ServerID {
		t.Fatalf("id changed between starts: %q then %q", first.ServerID, second.ServerID)
	}
}

// regression: an id that could not be read for a moment was replaced by a new one, and every
// app would have taken this for another server.
func TestRegressionAnIDThatCannotBeReadIsNotReplaced(t *testing.T) {
	dir := t.TempDir()
	first, err := ResolveIdentity(dir, "127.0.0.1:8098")
	if err != nil {
		t.Fatal(err)
	}
	at := filepath.Join(dir, "server-id")
	os.Chmod(at, 0)
	if got, err := ResolveIdentity(dir, "127.0.0.1:8098"); err == nil {
		t.Errorf("made a new one: %s", got.ServerID)
	}
	os.Chmod(at, 0o600)
	if again, err := ResolveIdentity(dir, "127.0.0.1:8098"); err != nil || again.ServerID != first.ServerID {
		t.Errorf("%q (%v), want %q", again.ServerID, err, first.ServerID)
	}
}
