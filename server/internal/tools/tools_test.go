package tools

import (
	"errors"
	"os"
	"path/filepath"
	"testing"
)

// The server depended on Homebrew's ffprobe, which no longer has builds for
// Intel Macs: with it gone, new files had no runtimes, codecs or chapters.
func TestRegressionTheAppsOwnToolComesFirst(t *testing.T) {
	contents := filepath.Join(t.TempDir(), "Lumiere.app", "Contents")
	server := filepath.Join(contents, "Resources", "lumiered")
	helper := filepath.Join(contents, "Helpers", "ffprobe")
	for _, folder := range []string{filepath.Dir(server), filepath.Dir(helper)} {
		if err := os.MkdirAll(folder, 0o755); err != nil {
			t.Fatal(err)
		}
	}
	onPath := func(string) (string, error) { return "/somewhere/ffprobe", nil }

	if got := find("ffprobe", server, onPath); got != "/somewhere/ffprobe" {
		t.Fatalf("with none in the app: %q", got)
	}
	// Half a copy is not a program.
	if err := os.WriteFile(helper, []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
	if got := find("ffprobe", server, onPath); got != "/somewhere/ffprobe" {
		t.Fatalf("a file that cannot run was chosen: %q", got)
	}
	if err := os.Chmod(helper, 0o755); err != nil {
		t.Fatal(err)
	}
	if got := find("ffprobe", server, onPath); got != helper {
		t.Fatalf("the app's own copy was passed over for %q", got)
	}
}

func TestNoToolIsEmptyNotAnError(t *testing.T) {
	none := func(string) (string, error) { return "", errors.New("none") }
	if got := find("no-such-tool", "", none); got != "" {
		t.Fatalf("found %q", got)
	}
}
