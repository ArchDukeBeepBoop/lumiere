package scanner

import (
	"bytes"
	"os"
	"path/filepath"
	"strconv"
	"testing"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/media"
)

// regression: a video whose download never finished looked like any other until it was played.
func TestRegressionAnIncompleteVideoIsKnown(t *testing.T) {
	background.Used()
	s := testScanner(t)
	root := t.TempDir()
	whole := append([]byte("RIFF"), bytes.Repeat([]byte{5}, 3<<20)...)
	files := map[string][]byte{"whole": whole, "hollow": make([]byte, len(whole))}
	for id, body := range files {
		path := filepath.Join(root, id+".avi")
		if err := os.WriteFile(path, body, 0o600); err != nil {
			t.Fatal(err)
		}
		mustExec(t, s, `INSERT INTO item (id, type, name, path, is_folder) VALUES (?, 'Movie', ?, ?, 0)`, id, id, path)
	}
	mustExec(t, s, `INSERT INTO item (id, type, name, path, is_folder) VALUES ('away', 'Movie', 'Away', ?, 0)`, filepath.Join(root, "away.avi"))

	before, _ := s.Store.LatestChange()
	checkFiles(s.Store, s.Log, 0)
	missing := func(id string) string {
		it, err := s.Store.ItemByID(id)
		if err != nil {
			t.Fatal(err)
		}
		return it.Missing
	}
	if missing("hollow") != media.MissingAll || missing("whole") != "" || missing("away") != "" {
		t.Errorf("hollow %q, whole %q, away %q", missing("hollow"), missing("whole"), missing("away"))
	}
	changes, err := s.Store.ChangesSince(before, 10)
	if err != nil || len(changes.Changed) != 1 || changes.Changed[0] != "hollow" {
		t.Errorf("the apps are told of %v (%v), want the one that is incomplete", changes.Changed, err)
	}
	// One that could not be read is not "whole": it is asked about again.
	if left, _ := s.Store.FilesToCheck(); len(left) != 1 || left[0].ID != "away" {
		t.Errorf("still to look at: %v", left)
	}

	// Downloaded again, at the same size: only the time gives it away.
	path := filepath.Join(root, "hollow.avi")
	os.WriteFile(path, whole, 0o600)
	os.Chtimes(path, time.Now(), time.Now().Add(time.Hour))
	checkFiles(s.Store, s.Log, 0)
	if got := missing("hollow"); got != "" {
		t.Errorf("a good copy in its place is still called %q", got)
	}
}

func TestADriveThatWentIsNotAskedOnAndOn(t *testing.T) {
	background.Used()
	s := testScanner(t)
	root := t.TempDir()
	for i := range 2 * tooManyUnread {
		// A folder opens and can't be read, as a file on a drive that went.
		folder := filepath.Join(root, strconv.Itoa(i))
		os.Mkdir(folder, 0o700)
		mustExec(t, s, `INSERT INTO item (id, type, name, path, is_folder, date_created) VALUES (?, 'Movie', 'x', ?, 0, '2026')`, i, folder)
	}
	path := filepath.Join(root, "last.avi")
	os.WriteFile(path, bytes.Repeat([]byte{5}, 2<<20), 0o600)
	mustExec(t, s, `INSERT INTO item (id, type, name, path, is_folder, date_created) VALUES ('last', 'Movie', 'x', ?, 0, '2001')`, path)
	checkFiles(s.Store, s.Log, 0)
	if left, _ := s.Store.FilesToCheck(); len(left) != 2*tooManyUnread+1 {
		t.Errorf("%d left to look at: it went on past a drive that is away", len(left))
	}
}

func mustExec(t *testing.T, s *Scanner, q string, args ...any) {
	t.Helper()
	if _, err := s.Store.DB.Exec(q, args...); err != nil {
		t.Fatal(err)
	}
}
