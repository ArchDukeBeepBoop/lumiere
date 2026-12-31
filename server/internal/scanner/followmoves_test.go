package scanner

import (
	"os"
	"path/filepath"
	"testing"

	"lumiere-server/internal/store"
)

// folderLibrary is a scanned library of plain folders.
func folderLibrary(t *testing.T, files ...string) (*Scanner, string) {
	t.Helper()
	s := testScanner(t)
	root := makeTree(t, files...)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('view', 'CollectionFolder', 'Clips', 1)`,
		`INSERT INTO item (id, type, name, is_folder, path) VALUES ('lib', 'Folder', 'Clips', 1, '` + root + `')`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('view', 'lib')`,
	} {
		if _, err := s.Store.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	return s, root
}

func shift(t *testing.T, from, to string) store.Move {
	t.Helper()
	os.MkdirAll(filepath.Dir(to), 0o755)
	if err := os.Rename(from, to); err != nil {
		t.Fatal(err)
	}
	return store.Move{From: from, To: to}
}

func text(t *testing.T, s *Scanner, q string, args ...any) string {
	t.Helper()
	var v string
	if err := s.Store.DB.QueryRow(q, args...).Scan(&v); err != nil {
		t.Fatalf("%s: %v", q, err)
	}
	return v
}

// regression: a moved file stayed in its old folder until a scan, and scans wait while anything
// plays: 24 files filed one after another between videos showed up 20 minutes later (2026-12-30).
func TestRegressionAMoveIsInTheRowsAtOnce(t *testing.T) {
	s, root := folderLibrary(t, "Inbox/Lantern.mp4", "Harbour/Ferry.mp4")
	from, to := filepath.Join(root, "Inbox/Lantern.mp4"), filepath.Join(root, "Harbour/Lantern.mp4")
	id := text(t, s, `SELECT id FROM item WHERE path = ?`, from)
	if _, err := s.Store.DB.Exec(`INSERT INTO stream (item_id, idx, type, is_external, path) VALUES (?, 9, 'Subtitle', 1, ?)`,
		id, filepath.Join(root, "Inbox/Lantern.en.srt")); err != nil {
		t.Fatal(err)
	}
	followed, left, err := s.FollowMoves([]store.Move{shift(t, from, to)})
	if err != nil || left != 0 || len(followed) != 1 {
		t.Fatalf("followed %d, left %d, %v", len(followed), left, err)
	}
	if got := text(t, s, `SELECT id FROM item WHERE path = ?`, to); got != id {
		t.Errorf("another row has the file: %s", got)
	}
	if got := text(t, s, `SELECT p.path FROM item i JOIN item p ON p.id = i.parent_id WHERE i.id = ?`, id); got != filepath.Join(root, "Harbour") {
		t.Errorf("filed under %s", got)
	}
	if got := text(t, s, `SELECT path FROM stream WHERE item_id = ? AND idx = 9`, id); got != filepath.Join(root, "Harbour/Lantern.en.srt") {
		t.Errorf("its subtitles are looked for at %s", got)
	}
	// The scan that comes later finds nothing to do.
	result, err := s.ScanLibrary("lib", root, nil)
	if err != nil || result.Moved+result.Added+result.Removed+result.Missing != 0 {
		t.Errorf("the next scan disagreed: %+v %v", result, err)
	}
}

func TestAFolderMovesWithWhatIsInItAndItsOldNameCanBeUsedAgain(t *testing.T) {
	s, root := folderLibrary(t, "Trips/Coast/Ferry.mp4", "Trips/Coast/Deep/Gull.mp4", "Old/Attic.mp4")
	from, to := filepath.Join(root, "Trips/Coast"), filepath.Join(root, "Old/Coast")
	id := text(t, s, `SELECT id FROM item WHERE path = ?`, from)
	if _, left, err := s.FollowMoves([]store.Move{shift(t, from, to)}); err != nil || left != 0 {
		t.Fatalf("left %d, %v", left, err)
	}
	if got := text(t, s, `SELECT id FROM item WHERE path = ?`, to); got != id {
		t.Errorf("the folder is another row now")
	}
	if got := text(t, s, `SELECT p.path FROM item i JOIN item p ON p.id = i.parent_id WHERE i.path = ?`, filepath.Join(to, "Deep/Gull.mp4")); got != filepath.Join(to, "Deep") {
		t.Errorf("what is inside it is under %s", got)
	}
	// A new folder where the old one was is a folder of its own, not the one that left.
	os.MkdirAll(from, 0o755)
	if err := os.WriteFile(filepath.Join(from, "Buoy.mp4"), make([]byte, minimumMediaBytes+2), 0o644); err != nil {
		t.Fatal(err)
	}
	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	if got := text(t, s, `SELECT p.path FROM item i JOIN item p ON p.id = i.parent_id WHERE i.path = ?`, filepath.Join(from, "Buoy.mp4")); got != from {
		t.Errorf("a file in the new folder is under %s", got)
	}
}

// The disk is believed, not the caller; what a scan must decide is left to it, untouched.
func TestAMoveThatIsNotPlainIsLeftForTheScan(t *testing.T) {
	s, root := folderLibrary(t, "Inbox/Lantern.mp4", "Harbour/Ferry.mp4", "Show/Season 1/Show S01E01.mp4", "Show/Season 1/Show S01E02.mp4")
	at := func(p string) string { return filepath.Join(root, p) }
	outside := filepath.Join(t.TempDir(), "Lantern.mp4")
	before := text(t, s, `SELECT group_concat(id || path || parent_id) FROM item WHERE path IS NOT NULL AND parent_id IS NOT NULL`)
	try := func(name string, move store.Move) {
		t.Helper()
		if followed, left, err := s.FollowMoves([]store.Move{move}); err != nil || left != 1 || len(followed) != 0 {
			t.Errorf("%s: followed %d, left %d, %v", name, len(followed), left, err)
		}
	}
	try("still where it was", store.Move{From: at("Inbox/Lantern.mp4"), To: at("Harbour/Lantern.mp4")})
	shift(t, at("Inbox/Lantern.mp4"), outside)
	try("not there", store.Move{From: at("Inbox/Lantern.mp4"), To: at("Harbour/Lantern.mp4")})
	try("out of the library", store.Move{From: at("Inbox/Lantern.mp4"), To: outside})
	os.WriteFile(at("Harbour/Lantern.mp4"), []byte("another file"), 0o644)
	try("another file of that name", store.Move{From: at("Inbox/Lantern.mp4"), To: at("Harbour/Lantern.mp4")})
	try("onto one that has a row", store.Move{From: at("Inbox/Lantern.mp4"), To: at("Harbour/Ferry.mp4")})
	try("an episode", shift(t, at("Show/Season 1/Show S01E01.mp4"), at("Show/Season 2/Show S01E01.mp4")))
	if after := text(t, s, `SELECT group_concat(id || path || parent_id) FROM item WHERE path IS NOT NULL AND parent_id IS NOT NULL`); after != before {
		t.Error("something was written all the same")
	}
	// A subtitle has no row, and holds nothing up.
	if followed, left, err := s.FollowMoves([]store.Move{{From: at("x.srt"), To: at("y.srt")}}); err != nil || left+len(followed) != 0 {
		t.Errorf("a file without a row: %d %d %v", len(followed), left, err)
	}
}
