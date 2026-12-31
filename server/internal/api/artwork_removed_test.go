package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"

	"lumiere-server/internal/store"
)

func TestARemovedBackdropStaysRemovedUntilOneIsChosen(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	id := "cccccccccccccccccccccccccccccccc"
	images := t.TempDir()
	pic := filepath.Join(images, "b.jpg")
	os.WriteFile(pic, []byte("backdrop"), 0o644)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES (?, 'Series', 'Show', 1)`, id)
	s.SetImage(id, "Backdrop", pic, "t1", 0)
	h := ArtworkHandler{Store: s, ImageDir: images, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	mux := http.NewServeMux()
	mux.HandleFunc("DELETE /Items/{id}/Images/{kind}", h.Delete)
	rec := httptest.NewRecorder()
	mux.ServeHTTP(rec, httptest.NewRequest("DELETE", "/Items/"+id+"/Images/Backdrop", nil))
	if rec.Code != http.StatusNoContent {
		t.Fatalf("status %d", rec.Code)
	}
	count := func() int {
		var n int
		s.DB.QueryRow(`SELECT count(*) FROM image WHERE item_id = ? AND kind = 'Backdrop'`, id).Scan(&n)
		return n
	}
	// An automatic pass filling what is missing — SetImage and a raw insert alike.
	s.SetImage(id, "Backdrop", pic, "auto", 0)
	s.DB.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?, 'Backdrop', 0, ?, 'raw')`, id, pic)
	if count() != 0 {
		t.Fatal("a removed backdrop is not put back by a pass")
	}
	if err := h.store(id, "Backdrop", picture(t, "mine")); err != nil || count() != 1 {
		t.Fatalf("choosing one sets it again: %v %d", err, count())
	}
	// A pass writing over a chosen picture is ignored.
	s.SetImage(id, "Backdrop", pic, "auto", 0)
	var path string
	s.DB.QueryRow(`SELECT path FROM image WHERE item_id = ? AND kind = 'Backdrop'`, id).Scan(&path)
	if filepath.Base(filepath.Dir(path)) != "chosen" {
		t.Fatalf("the choice stands: %q", path)
	}
}

func TestAChosenPictureDeletesTheOneItReplaces(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	id := "dddddddddddddddddddddddddddddddd"
	images := t.TempDir()
	old := filepath.Join(images, "metadata", id+"-primary.jpg")
	os.MkdirAll(filepath.Dir(old), 0o755)
	os.WriteFile(old, []byte("old poster"), 0o644)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES (?, 'Movie', 'Film', 0)`, id)
	s.SetImage(id, "Primary", old, "t0", 0)
	h := ArtworkHandler{Store: s, ImageDir: images, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	if err := h.store(id, "Primary", picture(t, "new poster")); err != nil {
		t.Fatal(err)
	}
	if _, err := os.Stat(old); !os.IsNotExist(err) {
		t.Fatal("the replaced poster's file is deleted")
	}
}

// regression: removing an episode's picture blanked the season that borrows it.
func TestRegressionAPictureSomethingElseShowsKeepsItsFile(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	images := t.TempDir()
	h := ArtworkHandler{Store: s, ImageDir: images, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	mux := http.NewServeMux()
	mux.HandleFunc("DELETE /Items/{id}/Images/{kind}", h.Delete)
	remove := func(id string) {
		mux.ServeHTTP(httptest.NewRecorder(), httptest.NewRequest("DELETE", "/Items/"+id+"/Images/Primary", nil))
	}
	pic, beside := filepath.Join(images, "e.jpg"), images+" of another"
	os.Mkdir(beside, 0o755)
	theirs := filepath.Join(beside, "x.jpg")
	os.WriteFile(pic, []byte("still"), 0o644)
	os.WriteFile(theirs, []byte("not ours"), 0o644)
	episode, season := "eeeeeeeeeeeeeeeeeeeeeeeeeeeeeeee", "dddddddddddddddddddddddddddddddd"
	other := "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
	s.SetImage(episode, "Primary", pic, "t", 0)
	s.SetImage(season, "Primary", pic, "inh-t", 0)
	s.SetImage(other, "Primary", theirs, "t", 0)
	there := func(p string) bool { _, err := os.Stat(p); return err == nil }
	if remove(episode); !there(pic) {
		t.Error("the season still shows it")
	}
	if remove(season); there(pic) {
		t.Error("nothing shows it now")
	}
	if remove(other); !there(theirs) {
		t.Error("a folder whose name begins like ours is not ours")
	}
}
