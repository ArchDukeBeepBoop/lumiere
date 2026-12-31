package api

import (
	"bytes"
	"io"
	"log/slog"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"

	"lumiere-server/internal/store"
)

// regression: One Piece 1124, Aria of a Starless Night and The Legend Is Born were sent as
// films for two years, a gigabyte of zeros each, and every player said "loading failed".
func TestRegressionAFileThatCannotPlaySaysWhy(t *testing.T) {
	dir := t.TempDir()
	db, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { db.Close() })
	write := func(name string, body []byte) string {
		path := filepath.Join(dir, name)
		if err := os.WriteFile(path, body, 0o644); err != nil {
			t.Fatal(err)
		}
		return path
	}
	hollow := append(make([]byte, 100<<10), "the last piece did arrive"...)
	image := append(make([]byte, 32<<10), bytes.Repeat([]byte("CD001"), 20<<10)...)
	files := map[string]string{
		"0000000000000000000000000000000a": write("whole.mkv", bytes.Repeat([]byte("film"), 30<<10)),
		"0000000000000000000000000000000b": write("hollow.mkv", hollow),
		"0000000000000000000000000000000c": write("nothing.mkv", nil),
		"0000000000000000000000000000000d": write("disc.iso", image),
		"0000000000000000000000000000000e": filepath.Join(dir, "moved away.mkv"),
		"0000000000000000000000000000000f": write("asleep.mkv", []byte("film")),
	}
	for id, path := range files {
		if _, err := db.DB.Exec(`INSERT INTO item (id, type, name, path, is_folder) VALUES (?, 'Movie', 'F', ?, 0)`, id, path); err != nil {
			t.Fatal(err)
		}
	}
	os.Chmod(filepath.Join(dir, "asleep.mkv"), 0)
	h := PlaybackHandler{Store: db, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	for _, c := range []struct {
		file, asked string
		want        int
	}{
		{"a", "", 200}, {"a", "bytes=0-", 206}, {"b", "", 422}, {"b", "bytes=0-", 422},
		{"b", "bytes=90000-", 206}, // seeking is not made to wait for a look at the beginning
		{"c", "", 422}, {"d", "bytes=0-", 206}, {"e", "", 404}, {"f", "", 503},
	} {
		r := httptest.NewRequest("GET", "/x", nil)
		r.SetPathValue("id", "0000000000000000000000000000000"+c.file)
		if c.asked != "" {
			r.Header.Set("Range", c.asked)
		}
		w := httptest.NewRecorder()
		h.Stream(w, r)
		if w.Code != c.want {
			t.Errorf("%s, asked for %q: %d, want %d", files["0000000000000000000000000000000"+c.file], c.asked, w.Code, c.want)
		}
	}
}
