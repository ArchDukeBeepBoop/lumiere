package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

func showArtFixture(t *testing.T) (*store.Store, IdentifyHandler) {
	t.Helper()
	dir := t.TempDir()
	s, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	for _, row := range [][4]string{
		{"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Series", "", ""}, {"bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "Season", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "1"}, {"cccccccccccccccccccccccccccccccc", "Season", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "2"},
	} {
		s.DB.Exec(`INSERT INTO item (id, type, name, parent_id, index_number, is_folder)
			VALUES (?, ?, ?, NULLIF(?, ''), NULLIF(?, ''), 1)`, row[0], row[1], row[0], row[2], row[3])
	}
	s.SetImage("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Backdrop", "/c/images/anilist/show-backdrop.jpg", "anilistbd", 0)
	s.SetImage("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", "Primary", "/c/images/seasons/s1.jpg", "anilists1", 0)
	s.SetImage("cccccccccccccccccccccccccccccccc", "Primary", "/c/images/chosen/s2-primary.jpg", "picked", 0)
	h := IdentifyHandler{Store: s, DataDir: dir, ImageDir: filepath.Join(dir, "images"),
		Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	return s, h
}

// regression: identifying a show changed its poster alone; the backdrop and
// every season poster stayed the old match's.
func TestIdentifyClearsTheOldMatchsShowArt(t *testing.T) {
	s, h := showArtFixture(t)
	body := `{"Name":"Show","ProviderIds":{"Tmdb":"123"}}`
	req := httptest.NewRequest(http.MethodPost, "/Items/RemoteSearch/Apply/x", strings.NewReader(body))
	req.SetPathValue("itemId", "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa")
	rec := httptest.NewRecorder()
	h.Apply(rec, req)
	if rec.Code != http.StatusNoContent {
		t.Fatalf("status %d: %s", rec.Code, rec.Body.String())
	}
	if got := h.currentSource("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "Backdrop"); got != "" {
		t.Fatalf("old backdrop kept: %q", got)
	}
	if got := s.CurrentPosterSource("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"); got != "" {
		t.Fatalf("old season poster kept: %q", got)
	}
}

func TestIdentifyNeverReplacesAHandPickedSeasonPoster(t *testing.T) {
	s, h := showArtFixture(t)
	h.reArtShow(t.Context(), "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "")
	if got := s.CurrentPosterSource("cccccccccccccccccccccccccccccccc"); got != store.SourceChosen {
		t.Fatalf("hand-picked season poster changed: %q", got)
	}
}

func TestIdentifyLeavesAFilmsArtAlone(t *testing.T) {
	s, h := showArtFixture(t)
	if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('dddddddddddddddddddddddddddddddd', 'Movie', 'Film', 0)`); err != nil {
		t.Fatal(err)
	}
	s.SetImage("dddddddddddddddddddddddddddddddd", "Backdrop", "/c/images/metadata/film-backdrop.jpg", "ff", 0)
	h.reArtShow(t.Context(), "dddddddddddddddddddddddddddddddd", "")
	if h.currentSource("dddddddddddddddddddddddddddddddd", "Backdrop") == "" {
		t.Fatal("a film's backdrop was cleared")
	}
}
