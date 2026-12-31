package metadata

import (
	"slices"
	"strings"
	"testing"
	"time"

	"lumiere-server/internal/store"
)

func (e *emptied) bare() string {
	e.Helper()
	pending, err := e.r.PendingArt(10)
	if err != nil {
		e.Fatal(err)
	}
	var ids []string
	for _, p := range pending {
		ids = append(ids, p.ID)
	}
	slices.Sort(ids)
	return strings.Join(ids, " ")
}

func (e *emptied) fetchArt(id, kind, name string) (bool, error) {
	e.Helper()
	pending, _ := e.r.PendingArt(10)
	for _, p := range pending {
		if p.ID == id {
			return e.r.EnrichArt(e.Context(), p)
		}
	}
	e.Fatalf("%s is not asked about", id)
	return false, nil
}

// regression: a poster or backdrop that did not arrive with the match was never tried again.
func TestRegressionAPictureThatDidNotArriveIsFetchedLater(t *testing.T) {
	e := askedAgain(t)
	e.web.pages["/3/tv/100"] = `{"id":100,"name":"Show","poster_path":"/show.jpg","backdrop_path":""}`
	wide := e.web.pages["/t/p/w1280/film-wide.jpg"]
	delete(e.web.pages, "/t/p/w1280/film-wide.jpg")
	if got := e.bare(); got != "film show" {
		t.Fatalf("asks about %q, want the two that are matched", got)
	}
	if got, err := e.fetchArt("film", "Movie", "Film"); !got || err == nil {
		t.Errorf("a poster came (%v), and the backdrop's failure was reported as %v", got, err)
	}
	e.web.pages["/t/p/w1280/film-wide.jpg"] = wide
	if _, err := e.fetchArt("film", "Movie", "Film"); err != nil {
		t.Fatal(err)
	}
	if e.r.Store.PictureSource("film", "Primary") == "" || e.r.Store.PictureSource("film", "Backdrop") == "" {
		t.Error("the film still has a picture missing")
	}
	// The show has no backdrop there: an answer, for a month.
	if _, err := e.fetchArt("show", "Series", "Show"); err != nil {
		t.Fatal(err)
	}
	if got := e.bare(); got != "" {
		t.Errorf("asks again about %q", got)
	}
	e.r.Store.SetItemValue("show", artAskedKind, time.Now().Add(-31*24*time.Hour).UTC().Format(time.RFC3339))
	if got := e.bare(); got != "show" {
		t.Errorf("a month later it asks about %q, want the show", got)
	}
}

// regression: a frame of the film stood in for a poster that was missing for a while, and stayed for
// good though TMDB had one (2026-12-28). One asked for with "Use Frame from File" is kept.
func TestRegressionAFrameGivesWayToThePoster(t *testing.T) {
	e := askedAgain(t)
	e.do(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES
		('film', 'Primary', 0, '/images/frames/film.jpg', 'f1'), ('film', 'Backdrop', 0, '/images/metadata/film-backdrop.jpg', 'b1'),
		('show', 'Primary', 0, '/images/chosen/show-primary.jpg', 'c1'), ('show', 'Backdrop', 0, '/images/metadata/show-backdrop.jpg', 'b2')`)
	if got := e.bare(); got != "film" {
		t.Fatalf("asks about %q, want the film with a stand-in", got)
	}
	if _, err := e.fetchArt("film", "Movie", "Film"); err != nil {
		t.Fatal(err)
	}
	if got := e.r.Store.PictureSource("film", "Primary"); got != store.SourceTMDB {
		t.Errorf("the film still wears %q", got)
	}
	// The show's backdrop is fetched, and its poster is not even asked for.
	e.web.pages["/3/tv/100"] = `{"id":100,"name":"Show","poster_path":"/show.jpg","backdrop_path":"/film-wide.jpg"}`
	e.do(`DELETE FROM image WHERE item_id = 'show' AND kind = 'Backdrop'`)
	if got, err := e.fetchArt("show", "Series", "Show"); !got || err != nil {
		t.Errorf("no backdrop came (%v, %v)", got, err)
	}
	if got := e.r.Store.PictureSource("show", "Primary"); got != store.SourceChosen {
		t.Errorf("the show's own poster is now %q", got)
	}
	if asked := strings.Join(e.web.asked, " "); strings.Contains(asked, "/w780/show.jpg") {
		t.Error("a poster nobody needs was downloaded")
	}
}

func TestSomebodysChoiceOfNoPictureStays(t *testing.T) {
	e := askedAgain(t)
	e.picked("film", "Primary")
	e.do(`INSERT INTO item_value (item_id, kind, value) VALUES ('film', 'art:removed', 'Backdrop'), ('show', 'lock:images', '1')`)
	if got := e.bare(); got != "" {
		t.Errorf("asks about %q: one had its backdrop removed, the other is locked", got)
	}
	asked := len(e.web.asked)
	if err := e.r.fetchImage("film", "Backdrop", "w1280/film-wide.jpg"); err != nil || len(e.web.asked) != asked {
		t.Errorf("a removed backdrop was fetched again (%v)", err)
	}
	// Two matches: which is right is for Identify. Another title's match: none of its pictures.
	e.do(`DELETE FROM item_value WHERE kind IN ('art:removed', 'lock:images')`, `INSERT INTO item_value (item_id, kind, value) VALUES ('show', 'provider:Tmdb', '101')`,
		`UPDATE item SET name = 'Something Else', production_year = 1950 WHERE id = 'film'`)
	if got := e.bare(); got != "film" {
		t.Errorf("asks about %q, want only the one with one match", got)
	}
	if got, err := e.fetchArt("film", "Movie", "Film"); got || err != nil {
		t.Errorf("took another title's picture (%v, %v)", got, err)
	}
}
