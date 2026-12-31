package logsafe

import (
	"bytes"
	"errors"
	"log/slog"
	"net/url"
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

// regression: a lookup that failed wrote its whole address to the log, and with it the title
// that was looked for (2026-12-27).
func TestRegressionALookupsAddressIsCutAtItsQuestion(t *testing.T) {
	var buf bytes.Buffer
	log := slog.New(New(slog.NewTextHandler(&buf, nil)))
	log.Info("lookup failed", "error", &url.Error{Op: "Get", Err: errors.New("no route to host"),
		URL: "https://example.org/3/search/tv?query=Quiet+Title&year=2011"})
	log.Info("lookup failed", "address", "http://example.org/find?title=Quiet%20Title more")
	out := buf.String()
	if strings.Contains(out, "Quiet") || strings.Contains(out, "2011") {
		t.Errorf("what was searched for reached the log:\n%s", out)
	}
	for _, kept := range []string{"https://example.org/3/search/tv", "no route to host"} {
		if !strings.Contains(out, kept) {
			t.Errorf("%q must stay readable:\n%s", kept, out)
		}
	}
}

// Which paths are private not known, none is written.
func TestEveryPathIsHiddenWhileThePrivateOnesAreNotKnown(t *testing.T) {
	HideEveryPath()
	defer SetPrivateRoots(nil)
	if Redact("/Volumes/M/Films/Heat.mkv") != Hidden {
		t.Error("a path was written with the private folders unknown")
	}
	if Redact("scan complete") != "scan complete" {
		t.Error("a line without a path must stay readable")
	}
}
