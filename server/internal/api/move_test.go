package api

import (
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

func moveFixture(t *testing.T) (*http.ServeMux, string, func(id, typ, path, lib string, folder bool)) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	root := t.TempDir()
	add := func(id, typ, path, lib string, folder bool) {
		full := id + strings.Repeat("0", 32-len(id))
		if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, path, library_id) VALUES (?, ?, ?, ?, ?, ?)`,
			full, typ, filepath.Base(path), folder, path, lib); err != nil {
			t.Fatal(err)
		}
	}
	h := HealthHandler{Store: s, Log: slog.New(slog.NewTextHandler(os.Stderr, nil))}
	mux := http.NewServeMux()
	h.Register(mux)
	return mux, root, add
}

func post(mux *http.ServeMux, target, body string) *httptest.ResponseRecorder {
	rec := httptest.NewRecorder()
	mux.ServeHTTP(rec, httptest.NewRequest("POST", target, strings.NewReader(body)))
	return rec
}

func touch(t *testing.T, path string) {
	t.Helper()
	os.MkdirAll(filepath.Dir(path), 0o755)
	if err := os.WriteFile(path, []byte("x"), 0o644); err != nil {
		t.Fatal(err)
	}
}

func exists(path string) bool { _, err := os.Stat(path); return err == nil }

// regression: the folder view had no way to move a file; it meant Finder and a rescan (2026-12-16).
func TestMoveItemsMovesFilesWithSidecarsAndFoldersAndUndoes(t *testing.T) {
	mux, root, add := moveFixture(t)
	src, dst := filepath.Join(root, "Inbox"), filepath.Join(root, "Show", "Season 01")
	touch(t, filepath.Join(src, "ep01.mkv"))
	touch(t, filepath.Join(src, "ep01.en.srt"))
	touch(t, filepath.Join(src, "Extras", "clip.mkv"))
	os.MkdirAll(dst, 0o755)
	add("a1", "Episode", filepath.Join(src, "ep01.mkv"), "lib", false)
	add("a2", "Folder", filepath.Join(src, "Extras"), "lib", true)
	add("d1", "Folder", dst, "lib", true)

	rec := post(mux, "/Lumiere/Items/Move", `{"Ids":["a1000000000000000000000000000000","a2000000000000000000000000000000"],"Folder":"d1000000000000000000000000000000"}`)
	if rec.Code != 200 {
		t.Fatalf("status %d: %s", rec.Code, rec.Body)
	}
	for _, p := range []string{"ep01.mkv", "ep01.en.srt", "Extras/clip.mkv"} {
		if !exists(filepath.Join(dst, p)) {
			t.Errorf("%s did not arrive", p)
		}
	}
	if exists(filepath.Join(src, "ep01.mkv")) {
		t.Error("the original is still there")
	}
	if rec := post(mux, "/Library/Health/UndoMove", ``); rec.Code != 200 {
		t.Fatalf("undo status %d", rec.Code)
	}
	for _, p := range []string{"ep01.mkv", "ep01.en.srt", "Extras/clip.mkv"} {
		if !exists(filepath.Join(src, p)) {
			t.Errorf("%s was not put back", p)
		}
	}
}

func TestMoveItemsIsAllOrNothing(t *testing.T) {
	mux, root, add := moveFixture(t)
	src, dst := filepath.Join(root, "A"), filepath.Join(root, "B")
	touch(t, filepath.Join(src, "one.mkv"))
	touch(t, filepath.Join(src, "two.mkv"))
	touch(t, filepath.Join(dst, "two.mkv")) // already there: refused, never overwritten
	add("f1", "Video", filepath.Join(src, "one.mkv"), "lib", false)
	add("f2", "Video", filepath.Join(src, "two.mkv"), "lib", false)
	add("d1", "Folder", dst, "lib", true)
	if rec := post(mux, "/Lumiere/Items/Move", `{"Ids":["f1000000000000000000000000000000","f2000000000000000000000000000000"],"Folder":"d1000000000000000000000000000000"}`); rec.Code != http.StatusConflict {
		t.Fatalf("status %d, want 409", rec.Code)
	}
	if !exists(filepath.Join(src, "one.mkv")) {
		t.Error("half a batch was left moved")
	}
}

func TestMoveItemsRefusesAnotherLibraryAndAFolderIntoItself(t *testing.T) {
	mux, root, add := moveFixture(t)
	touch(t, filepath.Join(root, "Private", "secret.mkv"))
	os.MkdirAll(filepath.Join(root, "Public"), 0o755)
	os.MkdirAll(filepath.Join(root, "Shows", "Inner"), 0o755)
	add("b1", "Video", filepath.Join(root, "Private", "secret.mkv"), "private", false)
	add("d1", "Folder", filepath.Join(root, "Public"), "public", true)
	add("c1", "Folder", filepath.Join(root, "Shows"), "public", true)
	add("c2", "Folder", filepath.Join(root, "Shows", "Inner"), "public", true)
	if rec := post(mux, "/Lumiere/Items/Move", `{"Ids":["b1000000000000000000000000000000"],"Folder":"d1000000000000000000000000000000"}`); rec.Code != http.StatusConflict {
		t.Errorf("moved across libraries: %d", rec.Code)
	}
	if rec := post(mux, "/Lumiere/Items/Move", `{"Ids":["c1000000000000000000000000000000"],"Folder":"c2000000000000000000000000000000"}`); rec.Code != http.StatusConflict {
		t.Errorf("moved a folder into itself: %d", rec.Code)
	}
	if !exists(filepath.Join(root, "Private", "secret.mkv")) || !exists(filepath.Join(root, "Shows", "Inner")) {
		t.Error("something moved that was refused")
	}
}
