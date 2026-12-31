package metadata

import (
	"context"
	"io"
	"log/slog"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"testing"
	"time"

	"lumiere-server/internal/store"
)

// standIn is TMDB for a test: what each address answers. An address it does not have is a
// 404, unless the web is down.
type standIn struct {
	mu     sync.Mutex
	pages  map[string]string
	status int // of everything, when set
	asked  []string
}

func (w *standIn) RoundTrip(r *http.Request) (*http.Response, error) {
	w.mu.Lock()
	defer w.mu.Unlock()
	at := r.URL.Path
	w.asked = append(w.asked, at)
	status, body := http.StatusOK, w.pages[at]
	if body == "" {
		status = http.StatusNotFound
	}
	if w.status != 0 {
		status, body = w.status, ""
	}
	return &http.Response{StatusCode: status, Status: http.StatusText(status), Header: http.Header{},
		Body: io.NopCloser(strings.NewReader(body)), Request: r}, nil
}

func jpeg(of string) string { return "\xff\xd8\xff\xe0 " + of }

func tagOf(body string) string {
	t := &TMDB{HTTP: &http.Client{Transport: &standIn{pages: map[string]string{"/t/p/x": body}}}}
	p, _ := t.Picture(context.Background(), "x")
	return p.Tag
}

// emptied is a library whose picture folder has been emptied: a show, its season and
// three episodes, a film, two people of one name, and nothing on disk.
type emptied struct {
	*testing.T
	store *store.Store
	web   *standIn
	r     *Restorer
	dir   string
	told  map[Outcome]int
}

func emptyLibrary(t *testing.T) *emptied {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1), ('film', 'Movie', 'Film', 0), ('own', 'Movie', 'Never matched', 0)`,
		`INSERT INTO item (id, type, name, parent_id, index_number, is_folder) VALUES ('s1', 'Season', 'Season 1', 'show', 1, 1)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('show', 'provider:Tmdb', '100'), ('film', 'provider:Tmdb', '7')`,
		`INSERT INTO item (id, type, name, series_id, parent_id, parent_index_number, index_number, path, is_folder) VALUES
		 ('e1', 'Episode', 'Pilot', 'show', 's1', 1, 1, '/m/Show/Show - 1x01 - Pilot.mkv', 0),
		 ('e2', 'Episode', 'Second', 'show', 's1', 1, 2, '/m/Show/Show - 1x02 - Second.mkv', 0),
		 ('e3', 'Episode', 'The Real Third', 'show', 's1', 1, 3, '/m/Show/Show - 1x03 - The Real Third.mkv', 0)`,
		`INSERT INTO person (item_id, person_id, name, role, type, sort_order) VALUES
		 ('film', 'smith1', 'Jo Smith', 'A', 'Actor', 0), ('show', 'smith2', 'Jo Smith', 'B', 'Actor', 0)`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	w := &standIn{pages: map[string]string{
		"/3/tv/100":  `{"poster_path":"/show.jpg","backdrop_path":"/show-wide.jpg"}`,
		"/3/movie/7": `{"poster_path":"/film.jpg","backdrop_path":""}`,
		"/3/tv/100/season/1": `{"poster_path":"/s1.jpg","episodes":[
			{"episode_number":1,"name":"Pilot","still_path":"/e1.jpg"},
			{"episode_number":2,"name":"The Real Third","still_path":"/e2-now.jpg"}]}`,
		"/3/movie/7/credits":          `{"cast":[{"name":"Jo Smith","profile_path":"/smith1.jpg"}]}`,
		"/3/tv/100/aggregate_credits": `{"cast":[{"name":"Jo Smith","profile_path":"/smith2.jpg"}]}`,
		"/t/p/w780/show.jpg":          jpeg("the show"),
		"/t/p/w1280/show-wide.jpg":    jpeg("the show, wide"),
		"/t/p/w780/film.jpg":          jpeg("the film"),
		"/t/p/w780/s1.jpg":            jpeg("season one"),
		"/t/p/w780/e1.jpg":            jpeg("the pilot"),
		"/t/p/w780/e2-now.jpg":        jpeg("another episode"),
		"/t/p/w185/smith1.jpg":        jpeg("one smith"),
		"/t/p/w185/smith2.jpg":        jpeg("another smith"),
	}}
	tmdb := NewTMDB("0123456789abcdef0123456789abcdef")
	tmdb.HTTP = &http.Client{Transport: w}
	e := &emptied{T: t, store: s, web: w, dir: t.TempDir(), told: map[Outcome]int{}}
	var mu sync.Mutex
	e.r = &Restorer{
		Enricher: &Enricher{Store: s, TMDB: tmdb, ImageDir: e.dir, Log: slog.New(slog.NewTextHandler(io.Discard, nil))},
		Wait:     func() bool { return true },
		Told:     func(o Outcome) { mu.Lock(); e.told[o]++; mu.Unlock() },
	}
	return e
}

// had records a picture whose file is gone; what was in it only its tag knows.
func (e *emptied) had(item, kind, folder, body string) string {
	e.Helper()
	at := filepath.Join(e.dir, folder, item+"-"+strings.ToLower(kind)+".jpg")
	if err := e.store.SetImage(item, kind, at, tagOf(body), 0); err != nil {
		e.Fatal(err)
	}
	return at
}

func (e *emptied) run() error {
	e.Helper()
	lost, err := e.store.LostPictures(e.dir)
	if err != nil {
		e.Fatal(err)
	}
	return e.r.Run(context.Background(), lost)
}

func (e *emptied) shows(item, kind, body string) {
	e.Helper()
	var at, tag string
	e.store.DB.QueryRow(`SELECT path, tag FROM image WHERE item_id = ? AND kind = ?`, item, kind).Scan(&at, &tag)
	if data, _ := os.ReadFile(at); string(data) != body || tag != tagOf(body) {
		e.Errorf("%s %s shows %q under %q, want %q", item, kind, data, tag, body)
	}
}

func (e *emptied) shot(item, kind string) bool {
	var n int
	e.store.DB.QueryRow(`SELECT count(*) FROM image WHERE item_id = ? AND kind = ?`, item, kind).Scan(&n)
	return n > 0
}

// regression: a picture whose file was gone stayed blank for good, or became a frame.
func TestRegressionLostPicturesComeBackAsTheyWere(t *testing.T) {
	e := emptyLibrary(t)
	e.had("show", "Primary", "metadata", jpeg("the show"))
	e.had("show", "Backdrop", "metadata", jpeg("the show, wide"))
	e.had("film", "Primary", "metadata", jpeg("the film"))
	e.had("s1", "Primary", "metadata", jpeg("season one"))
	e.had("e1", "Primary", "episodes", jpeg("the pilot"))
	e.had("smith1", "Primary", "metadata", jpeg("one smith"))
	e.had("smith2", "Primary", "metadata", jpeg("another smith"))
	before, _ := e.store.LatestChange()
	if err := e.run(); err != nil {
		t.Fatal(err)
	}
	e.shows("show", "Primary", jpeg("the show"))
	e.shows("show", "Backdrop", jpeg("the show, wide"))
	e.shows("film", "Primary", jpeg("the film"))
	e.shows("s1", "Primary", jpeg("season one"))
	e.shows("e1", "Primary", jpeg("the pilot"))
	// Two people of one name each keep their own face.
	e.shows("smith1", "Primary", jpeg("one smith"))
	e.shows("smith2", "Primary", jpeg("another smith"))
	if e.told[Same] != 7 || len(e.told) != 1 {
		t.Errorf("told %v", e.told)
	}
	if now, _ := e.store.LatestChange(); now != before {
		t.Error("the same picture back is not a change to tell anyone about")
	}
}

func TestNoAnswerLeavesTheRecord(t *testing.T) {
	for name, status := range map[string]int{"away": 503, "a refused key": 401} {
		e := emptyLibrary(t)
		e.web.status = status
		for _, id := range []string{"show", "film", "s1", "e1", "e2", "smith1"} {
			e.had(id, "Primary", "metadata", jpeg(id))
		}
		e.run()
		for _, id := range []string{"show", "film", "s1", "e1", "e2", "smith1"} {
			if !e.shot(id, "Primary") {
				t.Errorf("%s: the record of %s is gone", name, id)
			}
		}
		if status == 401 && len(e.web.asked) > atOnce {
			t.Errorf("a refused key was offered %d times", len(e.web.asked))
		}
	}
}

func TestATitleThatWearsAnotherPosterNowGetsItsOwnBack(t *testing.T) {
	e := emptyLibrary(t)
	e.had("film", "Primary", "metadata", jpeg("the film")) // comes back the same, so looking is worth it
	e.had("show", "Primary", "metadata", jpeg("the earlier poster"))
	e.web.pages["/3/tv/100/images"] = `{"posters":[{"file_path":"/ja.jpg","iso_639_1":"ja"},{"file_path":"/show.jpg","iso_639_1":"en"},{"file_path":"/old.jpg","iso_639_1":"en"}]}`
	e.web.pages["/t/p/w780/old.jpg"] = jpeg("the earlier poster")
	if err := e.run(); err != nil {
		t.Fatal(err)
	}
	e.shows("show", "Primary", jpeg("the earlier poster"))
	if e.told[Found] != 1 {
		t.Errorf("told %v", e.told)
	}
	if v, err := e.store.ItemValue("show", wasKind+"Primary"); v != "" || err != nil {
		t.Error("still marked as looked for")
	}
	for _, at := range e.web.asked {
		if at == "/t/p/w780/ja.jpg" {
			t.Error("the likeliest are tried first")
		}
	}
}

func TestWhatTMDBHasNoLongerIsDropped(t *testing.T) {
	e := emptyLibrary(t)
	e.had("film", "Backdrop", "metadata", jpeg("a backdrop"))
	e.had("e3", "Primary", "metadata", jpeg("not listed now"))
	e.had("own", "Primary", "metadata", jpeg("never matched"))
	// Its number is another episode's at TMDB now.
	e.had("e2", "Primary", "metadata", jpeg("the second, as it was"))
	if err := e.run(); err != nil {
		t.Fatal(err)
	}
	for _, l := range [][2]string{{"film", "Backdrop"}, {"e3", "Primary"}, {"own", "Primary"}, {"e2", "Primary"}} {
		if e.shot(l[0], l[1]) {
			t.Errorf("%s keeps the record of a picture that cannot come back", l[0])
		}
	}
	if e.told[None] != 4 {
		t.Errorf("told %v", e.told)
	}
}

func TestAHandPickedPictureIsLookedForAmongAllThereAre(t *testing.T) {
	e := emptyLibrary(t)
	e.had("show", "Backdrop", "chosen", jpeg("picked from TMDB"))
	e.had("film", "Primary", "chosen", jpeg("a file of their own"))
	e.web.pages["/3/tv/100/images"] = `{"backdrops":[{"file_path":"/a.jpg"},{"file_path":"/b.jpg"}]}`
	e.web.pages["/3/movie/7/images"] = `{"posters":[{"file_path":"/film.jpg","iso_639_1":"en"}]}`
	e.web.pages["/t/p/original/a.jpg"] = jpeg("another")
	e.web.pages["/t/p/original/b.jpg"] = jpeg("picked from TMDB")
	e.web.pages["/t/p/original/film.jpg"] = jpeg("the film, full size")
	if err := e.run(); err != nil {
		t.Fatal(err)
	}
	e.shows("show", "Backdrop", jpeg("picked from TMDB"))
	e.shows("film", "Primary", jpeg("the film")) // TMDB's, rather than nothing
}

func TestAPictureChosenMeanwhileStays(t *testing.T) {
	e := emptyLibrary(t)
	e.had("film", "Primary", "metadata", jpeg("the film"))
	lost, _ := e.store.LostPictures(e.dir)
	e.had("film", "Primary", "chosen", jpeg("picked just now"))
	if err := e.r.Run(context.Background(), lost); err != nil {
		t.Fatal(err)
	}
	var tag string
	e.store.DB.QueryRow(`SELECT tag FROM image WHERE item_id = 'film'`).Scan(&tag)
	if tag != tagOf(jpeg("picked just now")) {
		t.Error("the choice was written over")
	}
}

func TestABusyTMDBIsAskedAgainLater(t *testing.T) {
	defer func(d time.Duration) { busyFor = d }(busyFor)
	busyFor = time.Millisecond
	tries := 0
	err := patiently(context.Background(), func() error {
		if tries++; tries < 3 {
			return ErrBusy
		}
		return nil
	})
	if err != nil || tries != 3 {
		t.Errorf("%d tries, %v", tries, err)
	}
}
