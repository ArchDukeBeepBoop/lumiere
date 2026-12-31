package api

import (
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"testing"

	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// rowID is an item id made from a short name, "" for none.
func rowID(name string) string {
	if name == "" {
		return ""
	}
	return fmt.Sprintf("%032x", name)[:32]
}

// shelf is a library on a disk of its own, with its own Trash.
type shelf struct {
	t           *testing.T
	s           *store.Store
	h           RemovalHandler
	root, trash string
}

func newShelf(t *testing.T) shelf {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	disk := t.TempDir()
	x := shelf{t, s, RemovalHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))},
		filepath.Join(disk, "Shows"), filepath.Join(disk, ".Trashes", "501")}
	os.MkdirAll(x.root, 0o755)
	os.MkdirAll(x.trash, 0o755)
	was := media.TrashDir
	media.TrashDir = func(string) (string, error) { return x.trash, nil }
	t.Cleanup(func() { media.TrashDir = was; s.Close() })
	x.row("lib", "CollectionFolder", "", "", x.root)
	return x
}

func (x shelf) row(id, typ, parent, series, path string) {
	x.t.Helper()
	folder := typ == "Series" || typ == "Season" || typ == "CollectionFolder"
	if _, err := x.s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, parent_id, series_id, path) VALUES (?, ?, ?, ?, ?, NULLIF(?, ''), ?)`,
		rowID(id), typ, id, folder, rowID(parent), rowID(series), path); err != nil {
		x.t.Fatal(err)
	}
}

// file writes a file whose content is its own path, and files it in the library.
func (x shelf) file(id, series, path string) {
	x.t.Helper()
	full := filepath.Join(x.root, path)
	os.MkdirAll(filepath.Dir(full), 0o755)
	if err := os.WriteFile(full, []byte(path), 0o644); err != nil {
		x.t.Fatal(err)
	}
	x.row(id, "Episode", series, series, full)
}

func (x shelf) delete(id string) *httptest.ResponseRecorder {
	r := httptest.NewRequest("DELETE", "/Items/"+id+"?permanent=true", nil)
	r.SetPathValue("id", rowID(id))
	w := httptest.NewRecorder()
	x.h.Delete(w, r)
	return w
}

// contents is what every file under a folder holds, sorted.
func contents(dir string) []string {
	out := []string{}
	filepath.WalkDir(dir, func(path string, d os.DirEntry, err error) error {
		if err == nil && !d.IsDir() {
			data, _ := os.ReadFile(path)
			out = append(out, string(data))
		}
		return nil
	})
	sort.Strings(out)
	return out
}

// regression: files with one name deleted in the same second replaced each other in the Trash,
// and were gone for good.
func TestRegressionTheTrashNeverReplacesAFile(t *testing.T) {
	x := newShelf(t)
	var want []string
	x.row("show", "Series", "lib", "", "") // no folder of its own: its files go one by one
	for _, season := range []string{"1", "2", "3", "4"} {
		path := "Season " + season + "/01.mkv"
		x.file("ep"+season, "show", path)
		want = append(want, path)
	}
	if w := x.delete("show"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if got := contents(x.trash); strings.Join(got, "|") != strings.Join(want, "|") {
		t.Fatalf("the Trash holds %v, want all of %v", got, want)
	}
	// And Undo puts every one of them back where it was.
	w := httptest.NewRecorder()
	x.h.Untrash(w, httptest.NewRequest("POST", "/Items/Untrash", nil))
	for _, path := range want {
		if data, _ := os.ReadFile(filepath.Join(x.root, path)); string(data) != path {
			t.Errorf("%s came back as %q", path, data)
		}
	}
}

// regression: deleting a show moved its whole folder to the Trash with other titles' files in
// it — 39 shows here have such a folder, with 333 files of other titles (2026-12-27).
func TestRegressionDeletingAShowLeavesOtherTitlesFiles(t *testing.T) {
	x := newShelf(t)
	x.row("show", "Series", "lib", "", filepath.Join(x.root, "Show"))
	x.file("ep1", "show", "Show/01.mkv")
	x.row("spin", "Series", "lib", "", filepath.Join(x.root, "Show/Spin-off"))
	x.file("sp1", "spin", "Show/Spin-off/01.mkv")
	if w := x.delete("show"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if left := contents(x.root); strings.Join(left, "|") != "Show/Spin-off/01.mkv" {
		t.Errorf("left on the disk: %v, want only the other show's file", left)
	}
	if got := contents(x.trash); strings.Join(got, "|") != "Show/01.mkv" {
		t.Errorf("in the Trash: %v", got)
	}
	// A show whose folder is all its own goes as one thing.
	if w := x.delete("spin"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if _, err := os.Stat(filepath.Join(x.trash, "Spin-off", "01.mkv")); err != nil {
		t.Errorf("the folder did not go to the Trash whole: %v", err)
	}
	if w := x.delete("lib"); w.Code != http.StatusNotFound {
		t.Errorf("a whole library can be deleted this way: %d", w.Code)
	}
	if moved, _ := x.s.Remove(rowID("lib")); moved != 0 {
		t.Errorf("a whole library was taken out: %d rows", moved)
	}
}

// regression: with the drive unplugged a delete found no files, dropped the title and its
// watch history anyway, and the files came back unwatched with the drive.
func TestRegressionNothingIsDeletedWithTheDriveAway(t *testing.T) {
	x := newShelf(t)
	x.row("show", "Series", "lib", "", filepath.Join(x.root, "Show"))
	x.file("ep1", "show", "Show/01.mkv")
	x.s.DB.Exec(`INSERT INTO user_data (item_id, played, updated_at) VALUES (?, 1, 'now')`, rowID("ep1"))
	os.Rename(x.root, x.root+" unplugged")
	if w := x.delete("show"); w.Code != http.StatusConflict || !strings.Contains(w.Body.String(), "connected") {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	var kept, watched int
	x.s.DB.QueryRow(`SELECT count(*) FROM item WHERE name IN ('show', 'ep1')`).Scan(&kept)
	x.s.DB.QueryRow(`SELECT count(*) FROM user_data WHERE item_id = ?`, rowID("ep1")).Scan(&watched)
	if kept != 2 || watched != 1 {
		t.Errorf("%d rows and %d of history left, want 2 and 1", kept, watched)
	}
	// A file that is gone while its library is there is only a stale row, and goes.
	os.Rename(x.root+" unplugged", x.root)
	os.RemoveAll(filepath.Join(x.root, "Show"))
	if w := x.delete("show"); w.Code != 200 {
		t.Errorf("a title whose files are gone cannot be deleted: %d %s", w.Code, w.Body)
	}
}

// regression: when the Trash refused half-way, the files already in it stayed there with no Undo.
func TestRegressionARefusedDeletePutsBackWhatItMoved(t *testing.T) {
	x := newShelf(t)
	x.row("show", "Series", "lib", "", "")
	x.file("ep1", "show", "A/01.mkv")
	x.file("ep2", "show", "B/02.mkv")
	calls := 0
	media.TrashDir = func(string) (string, error) {
		if calls++; calls > 1 {
			return "", io.ErrClosedPipe
		}
		return x.trash, nil
	}
	if w := x.delete("show"); w.Code != http.StatusConflict {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if left := contents(x.root); len(left) != 2 {
		t.Errorf("left on the disk: %v, want both files", left)
	}
	var kept int
	x.s.DB.QueryRow(`SELECT count(*) FROM item WHERE type = 'Episode'`).Scan(&kept)
	if kept != 2 {
		t.Errorf("%d episodes left in the library, want 2", kept)
	}
}

// regression: deleting a removed title's file first put the title back in the library, with
// every other title removed in that second; if the Trash then refused, they all stayed.
func TestRegressionARemovedTitleIsDeletedAndRestoredAlone(t *testing.T) {
	x := newShelf(t)
	for _, n := range []string{"a", "b", "c"} {
		x.row(n, "Series", "lib", "", filepath.Join(x.root, n))
		x.file(n+"1", n, n+"/01.mkv")
		if moved, err := x.s.Remove(rowID(n)); err != nil || moved != 2 {
			t.Fatalf("remove %s: %d %v", n, moved, err)
		}
	}
	x.s.DB.Exec(`UPDATE removed_item SET removed_at = '2026-12-01T10:00:00Z'`)
	if removed, _ := x.s.Removed(); len(removed) != 3 || removed[0].Members != 2 {
		t.Fatalf("removed: %+v", removed)
	}
	if n, err := x.s.Restore(rowID("a")); err != nil || n != 2 {
		t.Errorf("restored %d rows (%v), want the show and its episode", n, err)
	}
	if w := x.delete("b"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if got := contents(x.trash); strings.Join(got, "|") != "b/01.mkv" {
		t.Errorf("in the Trash: %v", got)
	}
	if removed, _ := x.s.Removed(); len(removed) != 1 || removed[0].Name != "c" {
		t.Errorf("still removed: %+v, want only the third", removed)
	}
	if w := x.delete("nothing"); w.Code != http.StatusNotFound {
		t.Errorf("an unknown title answered %d", w.Code)
	}
}

// regression: when the watch history could not be read, a delete went ahead and Undo brought the
// files back without it.
func TestRegressionNothingIsDeletedWhenTheHistoryCannotBeRead(t *testing.T) {
	x := newShelf(t)
	x.row("show", "Series", "lib", "", "")
	x.file("ep1", "show", "Show/01.mkv")
	if _, err := x.s.DB.Exec(`ALTER TABLE user_data RENAME TO user_data_away`); err != nil {
		t.Fatal(err)
	}
	if w := x.delete("show"); w.Code == 200 {
		t.Error("the delete said it had worked")
	}
	if _, err := os.Stat(filepath.Join(x.root, "Show/01.mkv")); err != nil {
		t.Error("the file was moved to the Trash")
	}
}

// regression: Undo of a move said every file was back, whether or not it was.
func TestRegressionUndoCountsWhatWentBack(t *testing.T) {
	dir := t.TempDir()
	here := filepath.Join(dir, "moved.mkv")
	os.WriteFile(here, []byte("x"), 0o644)
	gone := store.Move{From: filepath.Join(dir, "was2.mkv"), To: filepath.Join(dir, "gone.mkv")}
	h := HealthHandler{Log: slog.New(slog.DiscardHandler)}
	left := h.takeBack([]store.Move{{From: filepath.Join(dir, "was.mkv"), To: here}, gone})
	if len(left) != 1 || left[0] != gone {
		t.Errorf("left %v, want the one that is not there", left)
	}
}
