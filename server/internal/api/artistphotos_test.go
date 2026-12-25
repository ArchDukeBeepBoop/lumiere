package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
	"lumiere-server/internal/wikidata"
)

func TestCommonsPathIsWhereCommonsKeepsIt(t *testing.T) {
	got := commonsPaths("Nirvana around 1992.jpg")
	if len(got) != 2 || got[1] != "/wikipedia/commons/1/19/Nirvana_around_1992.jpg" {
		t.Errorf("got %v", got)
	}
	if commonsPaths("Logo.svg") != nil {
		t.Error("a drawing is not a photo")
	}
}

func TestArtistsAreGivenPhotosAndAskedAboutOnce(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('music', 'fm')`,
		`INSERT INTO item (id, type, name, is_folder) VALUES ('a', 'MusicArtist', 'Known', 1), ('b', 'MusicArtist', 'Nobody', 1), ('c', 'MusicArtist', 'Gone', 1)`,
		`INSERT INTO item (id, type, name, library_id, artists, is_folder) VALUES ('t', 'Audio', '', 'fm', 'Known|Nobody|Gone', 0)`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	down := true
	asked := 0
	web := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		switch {
		case r.URL.Query().Get("query") != "":
			asked++
			w.Write([]byte(`{"results":{"bindings":[
				{"name":{"value":"Known"},"p":{"value":"wd/Q1"},"pic":{"value":"x/Known.jpg"}},
				{"name":{"value":"Gone"},"p":{"value":"wd/Q2"},"pic":{"value":"x/Gone.jpg"}}]}}`))
		case down:
			w.WriteHeader(http.StatusTooManyRequests)
		case strings.Contains(r.URL.Path, "/thumb/") || strings.Contains(r.URL.Path, "Gone"):
			http.NotFound(w, r)
		default:
			w.Write([]byte("\xff\xd8\xff\xe0 a photo"))
		}
	}))
	defer web.Close()
	images := t.TempDir()
	names := wikidata.NewClient()
	names.Endpoint = web.URL
	h := &ArtistPhotos{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil)), Names: names, Pictures: web.URL, ImageDir: func() string { return images }}
	noted := func() (n int) { s.DB.QueryRow(`SELECT count(*) FROM artist_photo`).Scan(&n); return }

	h.run()
	if noted() != 0 {
		t.Fatal("told to wait, it wrote the artists off")
	}
	down = false
	h.run()
	var path string
	s.DB.QueryRow(`SELECT path FROM image WHERE item_id = 'a' AND kind = 'Primary'`).Scan(&path)
	if _, err := os.Stat(path); err != nil {
		t.Errorf("Known has no photo: %v", err)
	}
	if noted() != 3 {
		t.Errorf("noted %d of 3", noted())
	}
	before := asked
	h.run()
	if asked != before {
		t.Error("asked again about artists just looked up")
	}
	v := s.Settings()
	v.ArtistPhotos = false
	s.SetSettings(v)
	s.DB.Exec(`DELETE FROM artist_photo`)
	if h.StartIfPending() {
		t.Error("looked while turned off in Settings")
	}
}
