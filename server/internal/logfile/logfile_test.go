package logfile

import (
	"io"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func TestTheLogRotatesAndKeepsFourOldCopies(t *testing.T) {
	dir := t.TempDir()
	w := Tee(io.Discard, dir)
	line := strings.Repeat("x", 1<<20) + "\n"
	for i := 0; i < 70; i++ {
		w.Write([]byte(line))
	}
	cur, err := os.Stat(filepath.Join(dir, "logs", "lumiered.log"))
	if err != nil || cur.Size() > limit {
		t.Fatalf("current log %v (%v), want under the limit", cur, err)
	}
	for _, n := range []string{"1", "2", "3", "4"} {
		if _, err := os.Stat(filepath.Join(dir, "logs", "lumiered.log."+n)); err != nil {
			t.Errorf("no rotated copy %s", n)
		}
	}
	if _, err := os.Stat(filepath.Join(dir, "logs", "lumiered.log.5")); err == nil {
		t.Error("a fifth old copy was kept")
	}
}

type brokenPipe struct{}

func (brokenPipe) Write(p []byte) (int, error) { return 0, os.ErrClosed }

func TestTheFileKeepsLoggingWhenStderrIsGone(t *testing.T) {
	dir := t.TempDir()
	w := Tee(brokenPipe{}, dir)
	if _, err := w.Write([]byte("after the controller went\n")); err != nil {
		t.Fatalf("a dead stderr failed the write: %v", err)
	}
	got, _ := os.ReadFile(filepath.Join(dir, "logs", "lumiered.log"))
	if !strings.Contains(string(got), "after the controller went") {
		t.Error("the line never reached the file")
	}
}

// regression: a log that could not be opened again after a rotation rotated again at every
// line, so four lines emptied its history.
func TestRegressionALogThatCannotBeOpenedKeepsItsOldCopies(t *testing.T) {
	dir := t.TempDir()
	logs := filepath.Join(dir, "logs")
	w := Tee(io.Discard, dir)
	w.Write([]byte(strings.Repeat("x", limit-3) + "\n"))
	if err := os.Rename(logs, logs+"-away"); err != nil {
		t.Fatal(err)
	}
	os.WriteFile(logs, nil, 0o600) // a file where the folder was: nothing opens in it
	w.Write([]byte("while it was away\n"))
	os.Remove(logs)
	os.Rename(logs+"-away", logs)
	for _, n := range []string{"1", "2", "3", "4"} {
		os.WriteFile(filepath.Join(logs, "lumiered.log."+n), []byte("copy "+n), 0o600)
	}
	os.WriteFile(filepath.Join(logs, "lumiered.log"), []byte("today\n"), 0o600)
	w.Write([]byte("back\n"))
	for _, n := range []string{"1", "2", "3", "4"} {
		if got, _ := os.ReadFile(filepath.Join(logs, "lumiered.log."+n)); string(got) != "copy "+n {
			t.Errorf("copy %s was pushed out: %.40q", n, got)
		}
	}
	if got, _ := os.ReadFile(filepath.Join(logs, "lumiered.log")); string(got) != "today\nback\n" {
		t.Errorf("the log: %.60q", got)
	}
}
