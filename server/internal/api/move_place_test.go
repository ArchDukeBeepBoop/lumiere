package api

import (
	"encoding/json"
	"net/http"
	"os"
	"path/filepath"
	"testing"
)

const moveView, moveRoot = "aa000000000000000000000000000000", "bb000000000000000000000000000000"

// placeFixture is a library whose view and folder have different ids, as they always have.
func placeFixture(t *testing.T) (*http.ServeMux, string, func(id, typ, path, lib string, folder bool)) {
	t.Helper()
	mux, root, add, s := moveFixtureStore(t)
	add("aa", "CollectionFolder", "", "", true)
	add("bb", "Folder", filepath.Join(root, "Films"), moveRoot, true)
	if _, err := s.DB.Exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?)`, moveView, moveRoot); err != nil {
		t.Fatal(err)
	}
	return mux, root, add
}

func moveBody(folder string, ids ...string) string {
	b, _ := json.Marshal(map[string]any{"Ids": ids, "Folder": folder})
	return string(b)
}

// regression: nothing could be moved to the top of a library (2026-12-30).
func TestRegressionAFileMovesToTheTopOfItsLibrary(t *testing.T) {
	mux, root, add := placeFixture(t)
	from := filepath.Join(root, "Films", "Box", "one.mkv")
	touch(t, from)
	add("f1", "Video", from, moveRoot, false)
	rec := post(mux, "/Lumiere/Items/Move", moveBody(moveView, "f1000000000000000000000000000000"))
	if rec.Code != 200 {
		t.Fatalf("status %d: %s", rec.Code, rec.Body)
	}
	to := filepath.Join(root, "Films", "one.mkv")
	if !exists(to) || exists(from) {
		t.Error("it is not at the top of the library")
	}
	// The app shows the move from this, before any scan.
	var said struct {
		Moved int
		Into  string
		Moves []struct{ From, To string }
	}
	if err := json.Unmarshal(rec.Body.Bytes(), &said); err != nil {
		t.Fatal(err)
	}
	if said.Moved != 1 || said.Into != moveRoot || len(said.Moves) != 1 || said.Moves[0].From != from || said.Moves[0].To != to {
		t.Errorf("the answer does not say what went where: %+v", said)
	}
}

// regression: a film's own folder has no row, and could neither move nor be moved into (2026-12-30).
func TestRegressionAFolderWithoutARowMovesByItsPath(t *testing.T) {
	mux, root, add := placeFixture(t)
	films := filepath.Join(root, "Films")
	touch(t, filepath.Join(films, "Lantern (2001)", "lantern.mkv"))
	touch(t, filepath.Join(films, "loose.mkv"))
	os.MkdirAll(filepath.Join(films, "Box"), 0o755)
	add("f1", "Video", filepath.Join(films, "loose.mkv"), moveRoot, false)
	add("d1", "Folder", filepath.Join(films, "Box"), moveRoot, true)
	lantern := filepath.Join(films, "Lantern (2001)")
	if rec := post(mux, "/Lumiere/Items/Move", moveBody(lantern, "f1000000000000000000000000000000")); rec.Code != 200 {
		t.Fatalf("into it: %d %s", rec.Code, rec.Body)
	}
	if rec := post(mux, "/Lumiere/Items/Move", moveBody("d1000000000000000000000000000000", lantern)); rec.Code != 200 {
		t.Fatalf("the folder itself: %d %s", rec.Code, rec.Body)
	}
	for _, name := range []string{"lantern.mkv", "loose.mkv"} {
		if !exists(filepath.Join(films, "Box", "Lantern (2001)", name)) {
			t.Errorf("%s did not arrive", name)
		}
	}
}

// A path is taken only for what is inside one of the libraries, links followed, and never across two.
func TestAMoveByPathStaysInItsLibrary(t *testing.T) {
	mux, root, add := placeFixture(t)
	films, outside := filepath.Join(root, "Films"), filepath.Join(root, "Outside")
	touch(t, filepath.Join(films, "one.mkv"))
	touch(t, filepath.Join(outside, "secret.txt"))
	touch(t, filepath.Join(root, "Films Two", "two.mkv"))
	os.MkdirAll(filepath.Join(films, "Box"), 0o755)
	if err := os.Symlink(outside, filepath.Join(films, "Link")); err != nil {
		t.Fatal(err)
	}
	add("f1", "Video", filepath.Join(films, "one.mkv"), moveRoot, false)
	const one = "f1000000000000000000000000000000"
	for name, folder := range map[string]string{
		"outside": outside, "a link out": filepath.Join(films, "Link"), "a way round": films + "/../Outside",
		"a name that begins the same": filepath.Join(root, "Films Two"), "nowhere": filepath.Join(films, "None"),
	} {
		if rec := post(mux, "/Lumiere/Items/Move", moveBody(folder, one)); rec.Code != http.StatusNotFound {
			t.Errorf("into %s: %d", name, rec.Code)
		}
	}
	box := filepath.Join(films, "Box")
	for name, id := range map[string]string{"outside": filepath.Join(outside, "secret.txt"), "the library itself": films} {
		if rec := post(mux, "/Lumiere/Items/Move", moveBody(box, id)); rec.Code != http.StatusConflict {
			t.Errorf("moving %s: %d", name, rec.Code)
		}
	}
	if !exists(filepath.Join(films, "one.mkv")) || !exists(filepath.Join(outside, "secret.txt")) {
		t.Error("something moved that was refused")
	}
}
