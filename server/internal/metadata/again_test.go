package metadata

import (
	"errors"
	"net/http"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

// asked is a library of one film and one show, each matched and filled in, with what the
// movie database says of them now.
func askedAgain(t *testing.T) *emptied {
	e := emptyLibrary(t)
	e.web.pages["/3/movie/7"] = `{"id":7,"title":"Film","release_date":"2001-01-01","overview":"What the match says.","vote_average":8,
		"genres":[{"name":"Drama"}],"production_companies":[{"name":"New Studio"}],"poster_path":"/film.jpg","backdrop_path":"/film-wide.jpg"}`
	e.web.pages["/3/movie/7/keywords"] = `{"keywords":[{"name":"sea"}]}`
	e.web.pages["/t/p/w1280/film-wide.jpg"] = jpeg("the film, wide")
	e.do(`UPDATE item SET overview = 'Typed by hand.', community_rating = 3, tagline = 'A line', official_rating = 'PG', production_year = 2001 WHERE id = 'film'`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('film', 'genre', 'Western'), ('film', 'studio', 'Old Studio')`)
	return e
}

func (e *emptied) do(statements ...string) {
	e.Helper()
	for _, q := range statements {
		if _, err := e.store.DB.Exec(q); err != nil {
			e.Fatalf("%s: %v", q, err)
		}
	}
}

func (e *emptied) again(id, typ, name string, over Over) error {
	return e.r.Again(e.Context(), Pending{ID: id, Type: typ, Name: name, Year: 2001}, over)
}

func (e *emptied) text(column, id string) (out string) {
	e.Helper()
	if err := e.store.DB.QueryRow(`SELECT COALESCE(CAST(`+column+` AS TEXT), '') FROM item WHERE id = ?`, id).Scan(&out); err != nil {
		e.Fatal(err)
	}
	return out
}

func (e *emptied) kinds(id, kind string) string {
	all, err := e.store.ItemValues(id, kind)
	if err != nil {
		e.Fatal(err)
	}
	return strings.Join(all, ",")
}

// picked is a picture chosen by hand, its file there.
func (e *emptied) picked(id, kind string) string {
	e.Helper()
	at := filepath.Join(e.dir, "chosen", id+"-"+strings.ToLower(kind)+".jpg")
	os.MkdirAll(filepath.Dir(at), 0o755)
	os.WriteFile(at, []byte(jpeg("picked")), 0o600)
	if err := e.store.SetImage(id, kind, at, tagOf(jpeg("picked")), 0); err != nil {
		e.Fatal(err)
	}
	return at
}

// regression: Replace Metadata and Artwork replaced nothing.
func TestRegressionReplacePutsTheMatchInPlaceOfWhatIsThere(t *testing.T) {
	e := askedAgain(t)
	e.picked("film", "Primary")
	e.do(`INSERT INTO item_value (item_id, kind, value) VALUES ('film', 'art:removed', 'Backdrop'), ('film', 'lock:studios', '1')`)
	if err := e.again("film", "Movie", "Film", Everything); err != nil {
		t.Fatal(err)
	}
	if got := e.text("overview", "film"); got != "What the match says." {
		t.Errorf("the description is still %q", got)
	}
	if got := e.text("community_rating", "film") + " " + e.kinds("film", "genre") + " " + e.kinds("film", "tag"); got != "8.0 Drama sea" {
		t.Errorf("rating, genre and tag are %q", got)
	}
	e.shows("film", "Primary", jpeg("the film"))
	e.shows("film", "Backdrop", jpeg("the film, wide"))
	// A locked field stays, and so does what the match says nothing of.
	if got := e.kinds("film", "studio"); got != "Old Studio" {
		t.Errorf("the locked studio became %q", got)
	}
	if got := e.text("tagline", "film") + e.text("official_rating", "film"); got != "A linePG" {
		t.Errorf("what the match is silent on became %q", got)
	}
}

// regression: what a title had was cleared before the movie database was asked.
func TestRegressionNoAnswerReplacesNothing(t *testing.T) {
	for _, over := range []Over{Gaps, Automatic, Everything} {
		e := askedAgain(t)
		at := e.picked("film", "Primary")
		e.web.status = http.StatusServiceUnavailable
		if err := e.again("film", "Movie", "Film", over); err == nil || errors.As(err, new(Refusal)) {
			t.Errorf("%d: no answer came and it was called %v", over, err)
		}
		if got := e.text("overview", "film") + e.kinds("film", "genre"); got != "Typed by hand.Western" {
			t.Errorf("%d: left with %q", over, got)
		}
		e.shows("film", "Primary", jpeg("picked"))
		if _, err := os.Stat(at); err != nil {
			t.Errorf("%d: the picture's file is gone", over)
		}
	}
	// The text came and the picture did not: the old picture stays until there is another.
	e := askedAgain(t)
	e.picked("film", "Primary")
	delete(e.web.pages, "/t/p/w780/film.jpg")
	if err := e.again("film", "Movie", "Film", Everything); err == nil {
		t.Error("a picture that did not come was called done")
	}
	e.shows("film", "Primary", jpeg("picked"))
}

// regression: Refresh searched by name beside a match, and gave the title a second one.
func TestRegressionRefreshGoesByTheMatchAndFillsGapsOnly(t *testing.T) {
	e := askedAgain(t)
	e.web.pages["/3/search/movie"] = `{"results":[{"id":8,"title":"Film","release_date":"2001-05-05","popularity":99}]}`
	e.web.pages["/3/movie/8"] = `{"id":8,"title":"Film","release_date":"2001-05-05","overview":"Another film of that name.","backdrop_path":"/other.jpg"}`
	e.web.pages["/t/p/w1280/other.jpg"] = jpeg("another film")
	e.picked("film", "Primary")
	if err := e.again("film", "Movie", "Film", Gaps); err != nil {
		t.Fatal(err)
	}
	if got := e.kinds("film", "provider:Tmdb"); got != "7" {
		t.Errorf("matched to %s", got)
	}
	for _, at := range e.web.asked {
		if strings.Contains(at, "/search/") {
			t.Error("searched by name")
		}
	}
	if got := e.text("overview", "film") + e.kinds("film", "genre"); got != "Typed by hand.Western" {
		t.Errorf("what was there became %q", got)
	}
	e.shows("film", "Primary", jpeg("picked"))
	e.shows("film", "Backdrop", jpeg("the film, wide")) // it had none
}

func TestALookUpThatCannotBeDoneSaysWhy(t *testing.T) {
	e := askedAgain(t)
	e.do(`INSERT INTO item_value (item_id, kind, value) VALUES ('show', 'provider:Tmdb', '101')`)
	if err := e.again("show", "Series", "Show", Gaps); err != ErrTwoMatches {
		t.Errorf("two matches: %v", err)
	}
	e.web.pages["/3/movie/7"] = `{"id":7,"title":"Something Else","release_date":"1950-01-01","overview":"Not this."}`
	if err := e.again("film", "Movie", "Film", Everything); err != ErrOtherTitle {
		t.Errorf("another title's match: %v", err)
	}
	if got := e.text("overview", "film"); got != "Typed by hand." {
		t.Errorf("and its text was taken: %q", got)
	}
	e.web.pages["/3/search/movie"], e.web.pages["/3/search/tv"] = `{"results":[]}`, `{"results":[]}`
	for range 3 {
		if err := e.again("own", "Movie", "Never matched", Gaps); err != ErrNoMatch {
			t.Errorf("nothing by this name: %v", err)
		}
	}
	// regression: each time it was asked left another mark.
	if got := e.kinds("own", "provider:none"); got == "" || strings.Contains(got, ",") {
		t.Errorf("marked as asked: %q", got)
	}
	e.do(`DELETE FROM item_value WHERE item_id = 'show'`)
	if err := e.again("e1", "Episode", "Pilot", Gaps); err != ErrNoShow {
		t.Errorf("an episode of a show with no match: %v", err)
	}
	if err := e.again("s1", "Season", "Season 1", Gaps); err != ErrNoShow {
		t.Errorf("its season: %v", err)
	}
}

// regression: a season matched by hand lost the poster just picked for it.
func TestRegressionASeasonMatchedByHandKeepsItsPosterAndItsEpisodesFollow(t *testing.T) {
	e := askedAgain(t)
	e.web.pages["/3/tv/200/season/2"] = `{"poster_path":"/s1.jpg","episodes":[
		{"episode_number":1,"name":"Another Beginning","overview":"New story.","still_path":"/e1.jpg"},
		{"episode_number":2,"name":"Another Second","still_path":""}]}`
	e.do(`INSERT INTO item_value (item_id, kind, value) VALUES ('s1', 'provider:Tmdb', '200'), ('s1', 'provider:TmdbSeason', '2'),
		 ('e2', 'lock:name', '1'), ('e1', 'episode:enriched', 'then')`,
		`UPDATE item SET overview = 'Old story.', season_id = 's1', path = '/m/' || id || '.mkv' WHERE type = 'Episode'`)
	e.picked("s1", "Primary")
	e.had("e1", "Primary", "episodes", jpeg("the old match's"))
	if err := e.again("s1", "Season", "Season 1", Automatic); err != nil {
		t.Fatal(err)
	}
	e.shows("s1", "Primary", jpeg("picked"))
	if slices.Contains(e.web.asked, "/t/p/w780/s1.jpg") {
		t.Error("a poster was fetched to go over the picked one")
	}
	e.shows("e1", "Primary", jpeg("the pilot"))
	if got := e.text("name", "e1") + " " + e.text("overview", "e1"); got != "Another Beginning New story." {
		t.Errorf("the first episode is %q", got)
	}
	if got := e.text("name", "e2") + " " + e.text("overview", "e2"); got != "Second Old story." {
		t.Errorf("the second, its name locked and no story given, is %q", got)
	}
	// Replace is asked for over what was picked by hand too.
	if err := e.again("s1", "Season", "Season 1", Everything); err != nil {
		t.Fatal(err)
	}
	e.shows("s1", "Primary", jpeg("season one"))
}

// regression: a description emptied on purpose, or a list made shorter, was filled again.
func TestRegressionWhatWasClearedByHandStaysCleared(t *testing.T) {
	e := askedAgain(t)
	e.do(`UPDATE item SET overview = '' WHERE id = 'film'`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('film', 'lock:overview', '1')`)
	e.web.pages["/3/movie/7"] = strings.Replace(e.web.pages["/3/movie/7"], `{"name":"Drama"}`, `{"name":"Drama"},{"name":"Western"}`, 1)
	if err := e.again("film", "Movie", "Film", Gaps); err != nil {
		t.Fatal(err)
	}
	if got := e.text("overview", "film"); got != "" {
		t.Errorf("filled with %q", got)
	}
	if got := e.kinds("film", "genre"); got != "Western" {
		t.Errorf("the list is %q again", got)
	}
}

// The other kind's number: a film's folder filed as a show.
func TestATitleFoundAsTheOtherKindIsNoFailure(t *testing.T) {
	e := askedAgain(t)
	e.do(`INSERT INTO item (id, type, name, production_year, is_folder) VALUES ('odd', 'Series', 'Film', 2001, 1)`)
	e.web.pages["/3/search/tv"] = `{"results":[]}`
	e.web.pages["/3/search/movie"] = `{"results":[{"id":7,"title":"Film","release_date":"2001-01-01","popularity":9}]}`
	if err := e.again("odd", "Series", "Film", Gaps); err != nil {
		t.Errorf("found and filled in, and called %v", err)
	}
	if got := e.text("overview", "odd"); got != "What the match says." {
		t.Errorf("filled with %q", got)
	}

}
