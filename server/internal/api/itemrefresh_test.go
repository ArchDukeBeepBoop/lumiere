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

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

const (
	filmID   = "11111111111111111111111111111111"
	seriesID = "22222222222222222222222222222222"
	seasonID = "33333333333333333333333333333333"
	oneID    = "44444444444444444444444444444444"
	setID    = "55555555555555555555555555555555"
)

const tmdbAPI, tmdbPictures = "api.themoviedb.org/3", "image.tmdb.org/t/p"

// matched is a server with a film, a show and a collection that the movie database knows,
// each with a poster picked by hand.
type matched struct {
	*testing.T
	s   *store.Store
	h   ItemRefreshHandler
	web *webSays
}

func newMatched(t *testing.T) matched {
	dir := t.TempDir()
	s, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	m := matched{t, s, ItemRefreshHandler{Store: s, DataDir: dir, ImageDir: filepath.Join(dir, "cache", "images"), Log: slog.New(slog.NewTextHandler(io.Discard, nil))},
		standInForTheWeb(t, map[string]string{
			tmdbAPI + "/movie/7":             `{"id":7,"title":"Film","release_date":"2001-01-01","overview":"What the match says.","poster_path":"/film.jpg"}`,
			tmdbAPI + "/movie/7/credits":     `{"cast":[]}`,
			tmdbAPI + "/movie/7/keywords":    `{"keywords":[]}`,
			tmdbAPI + "/collection/9":        `{"id":9,"name":"Film Collection","overview":"All of them.","poster_path":"/set.jpg"}`,
			tmdbAPI + "/tv/200/season/2":     `{"poster_path":"/other.jpg","episodes":[{"episode_number":1,"name":"Another Beginning","overview":"New."}]}`,
			tmdbPictures + "/w780/film.jpg":  aJPEG("the film"),
			tmdbPictures + "/w780/set.jpg":   aJPEG("the set"),
			tmdbPictures + "/w780/other.jpg": aJPEG("another season"),
		})}
	if err := metadata.WriteToken(dir, "0123456789abcdef0123456789abcdef"); err != nil {
		t.Fatal(err)
	}
	m.do(`INSERT INTO item (id, type, name, production_year, overview, is_folder) VALUES
		('`+filmID+`', 'Movie', 'Film', 2001, 'Typed by hand.', 0), ('`+setID+`', 'BoxSet', 'Set', NULL, '', 1)`,
		`INSERT INTO item (id, type, name, is_folder) VALUES ('`+seriesID+`', 'Series', 'Show', 1)`,
		`INSERT INTO item (id, type, name, parent_id, series_id, index_number, is_folder) VALUES ('`+seasonID+`', 'Season', 'Season 1', '`+seriesID+`', '`+seriesID+`', 1, 1)`,
		`INSERT INTO item (id, type, name, parent_id, season_id, series_id, parent_index_number, index_number, overview, path, is_folder) VALUES
		 ('`+oneID+`', 'Episode', 'Pilot', '`+seasonID+`', '`+seasonID+`', '`+seriesID+`', 1, 1, 'Old.', '/m/one.mkv', 0)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('`+filmID+`', 'provider:Tmdb', '7'), ('`+setID+`', 'tmdb_collection', '9')`)
	for _, id := range []string{filmID, seasonID} {
		m.pick(id)
	}
	return m
}

func (m matched) do(statements ...string) {
	m.Helper()
	for _, q := range statements {
		if _, err := m.s.DB.Exec(q); err != nil {
			m.Fatalf("%s: %v", q, err)
		}
	}
}

func (m matched) pick(id string) {
	m.Helper()
	h := ArtworkHandler{Store: m.s, ImageDir: m.h.ImageDir, Log: m.h.Log}
	if err := h.store(id, "Primary", picture(m.T, "picked")); err != nil {
		m.Fatal(err)
	}
}

func (m matched) refresh(id, query string) *httptest.ResponseRecorder {
	r := httptest.NewRequest("POST", "/Items/"+id+"/Refresh"+query, nil)
	r.SetPathValue("id", id)
	w := httptest.NewRecorder()
	m.h.Refresh(w, r)
	return w
}

func (m matched) shows(id, want string) {
	m.Helper()
	var at string
	m.s.DB.QueryRow(`SELECT path FROM image WHERE item_id = ? AND kind = 'Primary'`, id).Scan(&at)
	if got, _ := os.ReadFile(at); string(got) != aJPEG(want) {
		m.Errorf("shows %q, want %q", got, want)
	}
}

func (m matched) says(id string) (name, overview string) {
	m.s.DB.QueryRow(`SELECT name, COALESCE(overview, '') FROM item WHERE id = ?`, id).Scan(&name, &overview)
	return
}

// regression: both apps ask with a small first letter, which was not read: Replace Metadata
// and Artwork never replaced anything.
func TestRegressionReplaceIsReadTheWayTheAppsSpellIt(t *testing.T) {
	m := newMatched(t)
	if w := m.refresh(filmID, "?metadataRefreshMode=FullRefresh&replaceAllMetadata=false&replaceAllImages=false"); w.Code != http.StatusNoContent {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	m.shows(filmID, "picked")
	if w := m.refresh(filmID, "?metadataRefreshMode=FullRefresh&replaceAllMetadata=true&replaceAllImages=true"); w.Code != http.StatusNoContent {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	m.shows(filmID, "the film")
	if _, overview := m.says(filmID); overview != "What the match says." {
		t.Errorf("the description is still %q", overview)
	}
	// A collection's pictures come from its film series.
	m.pick(setID)
	if w := m.refresh(setID, "?replaceAllImages=true"); w.Code != http.StatusNoContent {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	m.shows(setID, "the set")
}

// regression: a Refresh that could do nothing answered as if it had.
func TestRegressionARefreshThatDidNothingSaysWhy(t *testing.T) {
	m := newMatched(t)
	refused := func(id string, status int, says string) {
		t.Helper()
		if w := m.refresh(id, "?replaceAllMetadata=true"); w.Code != status || !strings.Contains(w.Body.String(), says) {
			t.Errorf("%d %s, want %d with %q", w.Code, w.Body, status, says)
		}
	}
	refused(oneID, http.StatusConflict, "show has no match")
	m.do(`DELETE FROM item_value WHERE kind = 'tmdb_collection'`, `INSERT INTO item_value (item_id, kind, value) VALUES ('`+filmID+`', 'provider:Tmdb', '8')`)
	refused(setID, http.StatusConflict, "no film series")
	refused(filmID, http.StatusConflict, "two matches")
	m.do(`DELETE FROM item_value WHERE value = '8'`)
	m.web.pages = nil
	refused(filmID, http.StatusBadGateway, "did not answer")
	m.shows(filmID, "picked")
	if _, overview := m.says(filmID); overview != "Typed by hand." {
		t.Errorf("with no answer the description became %q", overview)
	}
	metadata.WriteToken(m.h.DataDir, "")
	refused(filmID, http.StatusConflict, "no TMDB key")
	refused("99999999999999999999999999999999", http.StatusNotFound, "no such item")
}

// regression: the picture made from a collection's titles was given up for a poster that
// never came.
func TestRegressionACollectionKeepsItsMadePosterUntilTheRealOneIsThere(t *testing.T) {
	m := newMatched(t)
	m.s.SetItemValue(setID, "art:mosaic", "1")
	delete(m.web.pages, tmdbPictures+"/w780/set.jpg")
	if w := m.refresh(setID, ""); w.Code != http.StatusBadGateway {
		t.Errorf("%d %s", w.Code, w.Body)
	}
	if valueOf(t, m.s, setID, "art:mosaic") == "" {
		t.Error("no longer kept as a made one, so nothing makes it again")
	}
	m.web.pages[tmdbPictures+"/w780/set.jpg"] = aJPEG("the set")
	if w := m.refresh(setID, ""); w.Code != http.StatusNoContent || valueOf(t, m.s, setID, "art:mosaic") != "" {
		t.Errorf("%d %s", w.Code, w.Body)
	}
	m.shows(setID, "the set")
}

// regression: Identify on a season took away the poster picked with the match.
func TestRegressionIdentifyOnASeasonKeepsThePosterPickedWithIt(t *testing.T) {
	m := newMatched(t)
	m.do(`DELETE FROM image`)
	h := IdentifyHandler{Store: m.s, DataDir: m.h.DataDir, ImageDir: m.h.ImageDir, Log: m.h.Log}
	r := httptest.NewRequest("POST", "/Items/RemoteSearch/Apply/x", strings.NewReader(
		`{"Name":"Season 1","ProviderIds":{"Tmdb":"200","TmdbSeason":"2"},"ImageUrl":"https://`+tmdbPictures+`/w780/film.jpg"}`))
	r.SetPathValue("itemId", seasonID)
	w := httptest.NewRecorder()
	h.Apply(w, r)
	if w.Code != http.StatusNoContent {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	m.shows(seasonID, "the film")
	if name, overview := m.says(oneID); name != "Another Beginning" || overview != "New." {
		t.Errorf("its episode is still %q, %q", name, overview)
	}
}
