package scanner

import (
	"os"
	"path/filepath"
	"testing"
	"time"

	"lumiere-server/internal/background"
)

// twoLibraries is a scanned library holding one clip, and an empty one.
func twoLibraries(t *testing.T) (s *Scanner, from, to Root) {
	t.Helper()
	t.Setenv("PATH", "")
	s = testScanner(t)
	from = Root{LibraryID: "a", Path: makeTree(t, "Clips/Holiday.mp4", "Clips/Beach.mp4", "Clips/Snow.mp4", "Clips/Lake.mp4"), Name: "A"}
	to = Root{LibraryID: "b", Path: makeTree(t), Name: "B"}
	Run(s.Store, []Root{from, to}, s.Log)
	if n := count(t, s, `SELECT count(*) FROM item WHERE path LIKE '%.mp4'`); n != 4 {
		t.Fatalf("%d clips to begin with, want 4", n)
	}
	return s, from, to
}

func watching(t *testing.T, roots ...Root) (*Watcher, *watchState, *[][]Root) {
	t.Helper()
	background.Used()
	var asked [][]Root
	w := &Watcher{Roots: func() ([]Root, error) { return roots, nil }, Log: testScanner(t).Log, Settle: time.Minute,
		OnChange: func(changed []Root) bool { asked = append(asked, changed); return true }}
	st := &watchState{}
	w.step(st)
	return w, st, &asked
}

func touch(t *testing.T, root Root) {
	t.Helper()
	later := time.Now().Add(time.Duration(time.Now().UnixNano()%1e6) * time.Millisecond)
	if err := os.Chtimes(root.Path, later, later); err != nil {
		t.Fatal(err)
	}
}

// regression: one new file in one folder had all nine libraries read, eleven
// times in an hour while downloads were arriving.
func TestRegressionAChangeInOneLibraryScansThatOneAlone(t *testing.T) {
	a, b, c := Root{LibraryID: "a", Path: t.TempDir()}, Root{LibraryID: "b", Path: t.TempDir()}, Root{LibraryID: "c", Path: t.TempDir()}
	w, st, asked := watching(t, a, b, c)
	settled := func() { st.seenAt = time.Now().Add(-time.Hour); w.step(st) }

	touch(t, b)
	w.step(st)
	settled()
	if len(*asked) != 1 || len((*asked)[0]) != 1 || (*asked)[0][0] != b {
		t.Fatalf("asked to scan %v, want b alone", *asked)
	}
	settled()
	if len(*asked) != 1 {
		t.Fatal("scanned again with nothing changed")
	}

	// A file dragged from one to another changes both, and both are read at once,
	// even when the second changed a moment after the first.
	touch(t, a)
	w.step(st)
	touch(t, c)
	w.step(st)
	w.step(st)
	if len(*asked) != 1 {
		t.Fatal("scanned the first of two libraries before the second settled")
	}
	settled()
	if len(*asked) != 2 || len((*asked)[1]) != 2 {
		t.Fatalf("asked to scan %v, want a and c together", *asked)
	}

	// A drive that went away says nothing, however much else has changed.
	touch(t, a)
	w.step(st)
	if err := os.Remove(c.Path); err != nil {
		t.Fatal(err)
	}
	settled()
	if len(*asked) != 2 {
		t.Fatal("scanned with a library out of reach")
	}
}

func TestARefusedScanIsOfferedAgain(t *testing.T) {
	a, b := Root{LibraryID: "a", Path: t.TempDir()}, Root{LibraryID: "b", Path: t.TempDir()}
	w, st, _ := watching(t, a, b)
	var offered [][]Root
	w.OnChange = func(changed []Root) bool { offered = append(offered, changed); return len(offered) > 1 }
	touch(t, a)
	w.step(st)
	for range 3 {
		st.seenAt = time.Now().Add(-time.Hour)
		w.step(st)
	}
	if len(offered) != 2 || len(offered[1]) != 1 || offered[1][0] != a {
		t.Fatalf("offered %v, want a twice: refused, then taken", offered)
	}
}

func TestFilesThatKeepArrivingAreGatheredUp(t *testing.T) {
	st, settle := &watchState{}, 45*time.Second
	if got := st.wait(settle); got != settle {
		t.Errorf("the first waits %v, want %v", got, settle)
	}
	for i, want := range []time.Duration{2 * settle, 4 * settle, 4 * settle} {
		st.asked()
		if got := st.wait(settle); got != want {
			t.Errorf("after %d scans in a row it waits %v, want %v", i+1, got, want)
		}
	}
	st.askedAt = time.Now().Add(-time.Hour)
	if got := st.wait(settle); got != settle {
		t.Errorf("after a quiet hour it waits %v, want %v", got, settle)
	}
}

// regression: with only the library it left being read, a file moved during the
// scan would have been removed, with its picture and what was watched.
func TestRegressionAFileIsLookedForElsewhereBeforeItIsGone(t *testing.T) {
	s, from, to := twoLibraries(t)
	run(t, s, `INSERT INTO image (item_id, kind, path, tag) SELECT id, 'Primary', '/x.jpg', 't' FROM item WHERE path LIKE '%Holiday.mp4'`)
	if err := os.Rename(filepath.Join(from.Path, "Clips/Holiday.mp4"), filepath.Join(to.Path, "Holiday.mp4")); err != nil {
		t.Fatal(err)
	}
	RunChanged(s.Store, []Root{from}, []Root{from, to}, s.Log)
	if n := count(t, s, `SELECT count(*) FROM item i JOIN image g ON g.item_id = i.id
		WHERE i.path LIKE '%Holiday.mp4' AND i.library_id = 'b'`); n != 1 {
		t.Error("the moved clip did not keep its picture")
	}
	if p := Snapshot(); p.Moved != 1 || p.Removed != 0 || p.Added != 0 {
		t.Errorf("moved %d removed %d added %d, want 1, 0 and 0", p.Moved, p.Removed, p.Added)
	}

	// Really gone, it leaves.
	if err := os.Remove(filepath.Join(from.Path, "Clips/Beach.mp4")); err != nil {
		t.Fatal(err)
	}
	RunChanged(s.Store, []Root{from}, []Root{from, to}, s.Log)
	if n := count(t, s, `SELECT count(*) FROM item WHERE path LIKE '%Beach.mp4'`); n != 0 {
		t.Error("a deleted clip is still listed")
	}
}

func TestAScanOfOneLibraryLeavesTheOthersAlone(t *testing.T) {
	s, from, to := twoLibraries(t)
	named := 0
	AfterScan = func(int) { named++ }
	defer func() { AfterScan = nil }()

	RunChanged(s.Store, []Root{to}, []Root{from, to}, s.Log)
	if n := count(t, s, `SELECT count(*) FROM item WHERE path LIKE '%.mp4'`); n != 4 {
		t.Errorf("%d clips after the other library was scanned, want 4", n)
	}
	p := Snapshot()
	if p.Files != 4 || p.Running || p.Ended == "" {
		t.Errorf("files %d running %v ended %q, want every file on disk and an end", p.Files, p.Running, p.Ended)
	}
	if named != 0 {
		t.Error("tidied and named after finding nothing")
	}

	body := make([]byte, minimumMediaBytes+1)
	if err := os.WriteFile(filepath.Join(to.Path, "New.mp4"), body, 0o644); err != nil {
		t.Fatal(err)
	}
	RunChanged(s.Store, []Root{to}, []Root{from, to}, s.Log)
	if p := Snapshot(); p.Added != 1 || p.Files != 5 || named != 1 {
		t.Errorf("added %d files %d named %d, want 1, 5 and 1", p.Added, p.Files, named)
	}
	// A whole scan always tidies, found or not.
	Run(s.Store, []Root{from, to}, s.Log)
	if named != 2 {
		t.Error("a whole scan did not tidy")
	}
}

func TestAShowIsMergedIntoTheOneWhoseFolderHoldsIt(t *testing.T) {
	s := testScanner(t)
	run(t, s, `INSERT INTO item (id, type, name, path, is_folder) VALUES
		('keep', 'Series', 'Lantern', '/m/Lantern', 1), ('other', 'Series', 'Lantern', '/m/Lantern (2023)', 1),
		('dupe', 'Series', 'Lantern', NULL, 1), ('stray', 'Series', 'Lantern', NULL, 1), ('bare', 'Series', 'Harbour', '/m/Harbour', 1)`)
	run(t, s, `INSERT INTO item (id, type, name, path, series_id, is_folder) VALUES
		('e1', 'Episode', '1', '/m/Lantern/Season 1/1.mkv', 'dupe', 0), ('e2', 'Episode', '2', '/m/Lantern Tales/2.mkv', 'stray', 0),
		('e3', 'Episode', '3', '/m/Harbour/3.mkv', 'bare', 0)`)
	run(t, s, `INSERT INTO image (item_id, kind, path, tag) VALUES ('keep', 'Primary', '/x.jpg', 't'), ('other', 'Primary', '/y.jpg', 't')`)
	pairs, err := duplicateSeries(s.Store.DB)
	if err != nil || len(pairs) != 1 || pairs[0] != (sameShow{"dupe", "keep"}) {
		t.Fatalf("merges %v (%v), want dupe into keep and nothing else", pairs, err)
	}
	if err := mergeDuplicateSeries(s.Store.DB, s.Log); err != nil {
		t.Fatal(err)
	}
	if n := count(t, s, `SELECT count(*) FROM item WHERE id = 'e1' AND series_id = 'keep'`); n != 1 {
		t.Error("the episode did not follow")
	}
}
