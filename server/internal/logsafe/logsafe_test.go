package logsafe

import (
	"bytes"
	"errors"
	"log/slog"
	"strings"
	"testing"
)

// Regression: the scan and metadata passes wrote private titles and paths into
// the server log in plain text (2026-12-14).
func TestRegressionPrivatePathsNeverReachTheLog(t *testing.T) {
	SetPrivateRoots([]string{"/Volumes/M/Private", "/Users/me/Hidden/"})
	defer SetPrivateRoots(nil)
	var buf bytes.Buffer
	log := slog.New(New(slog.NewTextHandler(&buf, nil)))
	log.Info("scan: could not add", "path", "/Volumes/M/Private/Show/ep1.mkv",
		"error", errors.New("open /Users/me/Hidden/a.mp4: denied"))
	log.With("from", "/Volumes/M/Private/x.mkv").Info("moved", slog.Group("g", "p", "/Volumes/M/Private/y"))
	log.Info("scan: could not add", "path", "/Volumes/M/Films/Heat.mkv")
	out := buf.String()
	for _, leaked := range []string{"Private/Show", "Hidden/a.mp4", "Private/x.mkv", "Private/y"} {
		if strings.Contains(out, leaked) {
			t.Errorf("%q reached the log:\n%s", leaked, out)
		}
	}
	if !strings.Contains(out, "/Volumes/M/Films/Heat.mkv") {
		t.Errorf("a path outside the private libraries must stay readable:\n%s", out)
	}
	// A sibling folder that merely starts with the same letters is not private.
	if Redact("/Volumes/M/PrivateEye/film.mkv") == Hidden {
		t.Error("a folder sharing a prefix was hidden")
	}
}

// Regression: "scanned library=<name>" named a private library after every
// scan, after its paths were already hidden (2026-12-14).
func TestRegressionPrivateLibraryNamesNeverReachTheLog(t *testing.T) {
	SetPrivateNames([]string{"Secret Shelf"})
	defer SetPrivateNames(nil)
	var buf bytes.Buffer
	log := slog.New(New(slog.NewTextHandler(&buf, nil)))
	log.Info("scanned", "library", "Secret Shelf", "files", 3)
	log.Info("scanned", "library", "Films", "files", 9)
	out := buf.String()
	if strings.Contains(out, "Secret Shelf") {
		t.Errorf("a private library's name reached the log:\n%s", out)
	}
	if !strings.Contains(out, "library=Films") {
		t.Errorf("another library's name must stay readable:\n%s", out)
	}
}
