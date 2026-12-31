package api

import (
	"encoding/json"
	"os"
	"path/filepath"
	"testing"
)

// regression: a move was the library's only after a scan, and until then the change feed told the
// app the old folder again, undoing what its page showed (2026-12-30).
func TestRegressionTheLibraryKnowsOfAMoveWhenItAnswers(t *testing.T) {
	mux, root, add, s := moveFixtureStore(t)
	add("aa", "CollectionFolder", "", "", true)
	films := filepath.Join(root, "Films")
	add("bb", "Folder", films, moveRoot, true)
	if _, err := s.DB.Exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?)`, moveView, moveRoot); err != nil {
		t.Fatal(err)
	}
	from, box := filepath.Join(films, "one.mkv"), filepath.Join(films, "Box")
	to := filepath.Join(box, "one.mkv")
	touch(t, from)
	os.MkdirAll(box, 0o755)
	add("f1", "Video", from, moveRoot, false)
	add("d1", "Folder", box, moveRoot, true)
	const one, folder = "f1000000000000000000000000000000", "d1000000000000000000000000000000"
	if _, err := s.DB.Exec(`UPDATE item SET size = 1 WHERE id = ?`, one); err != nil {
		t.Fatal(err)
	}
	ask := func(path, body string) (settled bool) {
		t.Helper()
		rec := post(mux, path, body)
		var said struct{ Settled bool }
		if err := json.Unmarshal(rec.Body.Bytes(), &said); rec.Code != 200 || err != nil {
			t.Fatalf("%s: %d %s", path, rec.Code, rec.Body)
		}
		return said.Settled
	}
	at := func(want, parent string) {
		t.Helper()
		item, err := s.ItemByID(one)
		if err != nil || item.Path != want || item.ParentID != parent {
			t.Errorf("at %q in %q, %v", item.Path, item.ParentID, err)
		}
	}
	if !ask("/Lumiere/Items/Move", moveBody(folder, one)) {
		t.Error("a scan is asked for")
	}
	at(to, folder)
	if !ask("/Library/Health/UndoMove", "") {
		t.Error("undone, a scan is asked for")
	}
	at(from, moveRoot)
	// And one made in Finder, which the app only tells of.
	if err := os.Rename(from, to); err != nil {
		t.Fatal(err)
	}
	told, _ := json.Marshal(map[string]any{"Moves": []map[string]string{{"From": from, "To": to}}})
	if !ask("/Lumiere/Items/Followed", string(told)) {
		t.Error("a scan is asked for after Finder")
	}
	at(to, folder)
}
