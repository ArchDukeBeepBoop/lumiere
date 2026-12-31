package metadata

import (
	"io"
	"log/slog"
	"net/http"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

type webAnswers map[string]string

func (a webAnswers) RoundTrip(r *http.Request) (*http.Response, error) {
	body, ok := a[r.URL.Path]
	status := http.StatusOK
	if !ok {
		body, status = "{}", http.StatusServiceUnavailable
	}
	return &http.Response{StatusCode: status, Header: http.Header{}, Body: io.NopCloser(strings.NewReader(body)), Request: r}, nil
}

const oldStory = "Most girls waking up without any memory would panic, but not Rachel, who meets the killer Zack."
const newStory = "The Blood Angels search the darkness for their missing captain aboard a drifting warship."

func corrected(t *testing.T, web webAnswers) (*Enricher, Pending) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	for _, q := range []string{
		`INSERT INTO item (id, type, name, production_year, overview, community_rating, is_folder) VALUES ('a', 'Series', 'Angels', 2018, '` + oldStory + `', 7.1, 1)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('a', 'provider:Tmdb', '1'), ('a', 'studio', 'J.C.STAFF'), ('a', 'genre', 'Horror'), ('a', 'tag', 'amnesia'), ('a', 'credits:asked', 'x')`,
		`INSERT INTO person (item_id, person_id, name, role, type, sort_order) VALUES ('a', 'p', 'Haruka', 'Rachel', 'Actor', 0)`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	year := 2021
	if err := s.ApplyIdentification("a", store.Identification{Name: "Angels", Year: &year, ProviderIDs: map[string]string{"Tmdb": "2"}}); err != nil {
		t.Fatal(err)
	}
	tmdb := NewTMDB("k")
	tmdb.HTTP = &http.Client{Transport: web}
	e := &Enricher{Store: s, TMDB: tmdb, ImageDir: t.TempDir(), Log: slog.New(slog.DiscardHandler)}
	pending, err := e.PendingRematch(10)
	if err != nil || len(pending) != 1 {
		t.Fatalf("a corrected match is not waiting to be read: %v, %v", pending, err)
	}
	return e, pending[0]
}

var web = webAnswers{
	"/3/tv/2": `{"id":2,"name":"Angels","first_air_date":"2021-08-25","vote_average":8.2,"overview":"` + newStory + `",
		"genres":[{"name":"Animation"}],"networks":[{"name":"W TV"}],"production_companies":[{"name":"W TV"}],"origin_country":["GB"]}`,
	"/3/tv/2/aggregate_credits": `{"cast":[{"id":9,"name":"Toby","order":0,"roles":[{"character":"Captain"}]}],"crew":[]}`,
	"/3/tv/2/keywords":          `{"results":[{"name":"space"}]}`,
}

func overview(e *Enricher) (out string) {
	e.Store.DB.QueryRow(`SELECT COALESCE(overview, '') FROM item WHERE id = 'a'`).Scan(&out)
	return
}

func cast(e *Enricher) (out string) {
	e.Store.DB.QueryRow(`SELECT COALESCE(group_concat(name), '') FROM person WHERE item_id = 'a'`).Scan(&out)
	return
}

func values(e *Enricher, id, kind string) []string {
	all, _ := e.Store.ItemValues(id, kind)
	return all
}

func TestRegressionACorrectedMatchBringsItsOwnText(t *testing.T) {
	e, item := corrected(t, web)
	if done, err := e.Rematch(t.Context(), item); err != nil || !done {
		t.Fatalf("not read: %v %v", done, err)
	}
	if overview(e) != newStory || cast(e) != "Toby" {
		t.Errorf("still %q with %q", overview(e), cast(e))
	}
	for kind, want := range map[string]string{"studio": "W TV", "genre": "Animation", "tag": "space", "country": "GB"} {
		if got := strings.Join(values(e, "a", kind), ","); got != want {
			t.Errorf("%s is %q, want %q", kind, got, want)
		}
	}
	if len(values(e, "a", "match:before")) != 1 {
		t.Error("the old text was not kept")
	}
	if left, _ := e.PendingRematch(10); len(left) != 0 {
		t.Error("asked again for ever")
	}
}

func TestNoAnswerKeepsTheOldTextAndAsksAgain(t *testing.T) {
	for _, missing := range []string{"/3/tv/2", "/3/tv/2/aggregate_credits", "/3/tv/2/keywords"} {
		partial := webAnswers{}
		for path, body := range web {
			if path != missing {
				partial[path] = body
			}
		}
		e, item := corrected(t, partial)
		if _, err := e.Rematch(t.Context(), item); err == nil {
			t.Errorf("%s failed and it was called done", missing)
		}
		if overview(e) != oldStory || cast(e) != "Haruka" {
			t.Errorf("%s failed and the text was lost", missing)
		}
		if left, _ := e.PendingRematch(10); len(left) != 1 {
			t.Errorf("%s failed and nothing asks again", missing)
		}
	}
}

func TestALockedDescriptionStays(t *testing.T) {
	e, item := corrected(t, web)
	e.Store.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('a', 'lock:overview', '1')`)
	e.Rematch(t.Context(), item)
	if overview(e) != oldStory || strings.Join(values(e, "a", "studio"), "") != "W TV" {
		t.Error("the lock was ignored, or held more than the description")
	}
}

func TestOnlyAnotherTitlesTextIsReplacedWhenChecking(t *testing.T) {
	e, item := corrected(t, web)
	e.Store.DB.Exec(`UPDATE item_value SET value = 'check' WHERE kind = 'match:refresh'`)
	own := "Aboard a drifting warship the Blood Angels look for a missing captain."
	e.Store.DB.Exec(`UPDATE item SET overview = ? WHERE id = 'a'`, own)
	if done, err := e.Rematch(t.Context(), item); err != nil || done || overview(e) != own {
		t.Errorf("a description of the right show was replaced: %v %v", done, err)
	}
	e, item = corrected(t, web)
	e.Store.DB.Exec(`UPDATE item_value SET value = 'check' WHERE kind = 'match:refresh'`)
	if done, _ := e.Rematch(t.Context(), item); !done || overview(e) != newStory {
		t.Error("another show's description was kept")
	}
}

func TestLibrariesKeptOffTheWebAreNotAsked(t *testing.T) {
	e, _ := corrected(t, web)
	e.Store.DB.Exec(`UPDATE item SET library_id = 'f' WHERE id = 'a'`)
	e.Store.DB.Exec(`INSERT INTO library_folder (view_id, folder_id) VALUES ('v', 'f')`)
	e.Store.SetMeta(store.MetaLookupSkipped, "v")
	if left, _ := e.PendingRematch(10); len(left) != 0 {
		t.Error("a title kept off the web was going to be looked up")
	}
}

func TestSeedMarksTitlesSharingADescriptionOnce(t *testing.T) {
	e, item := corrected(t, web)
	e.rematched(item.ID)
	e.Store.DB.Exec(`INSERT INTO item (id, type, name, overview, is_folder) VALUES ('b', 'Series', 'Angels', '` + oldStory + `', 1), ('c', 'Series', 'Else', 'Its own story', 1)`)
	e.Store.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('b', 'provider:Tmdb', '1'), ('c', 'provider:Tmdb', '3')`)
	if n, err := e.Store.SeedMatchRefresh(); err != nil || n != 2 {
		t.Fatalf("marked %d (%v), want the two that share one", n, err)
	}
	if n, _ := e.Store.SeedMatchRefresh(); n != 0 {
		t.Error("marked again")
	}
}

func TestRegressionATitleWithTwoMatchesIsNotRewrittenFromEither(t *testing.T) {
	e, _ := corrected(t, web)
	e.Store.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('a', 'provider:Tmdb', '3')`)
	if left, err := e.PendingRematch(10); err != nil || len(left) != 0 {
		t.Fatalf("a title with two matches is listed %d times (%v)", len(left), err)
	}
	// Identify settles it, and then it is read.
	if err := e.Store.ApplyIdentification("a", store.Identification{Name: "Angels", ProviderIDs: map[string]string{"Tmdb": "2"}}); err != nil {
		t.Fatal(err)
	}
	if left, _ := e.PendingRematch(10); len(left) != 1 || left[0].TmdbID != "2" {
		t.Errorf("settled, and still not read: %v", left)
	}
}
