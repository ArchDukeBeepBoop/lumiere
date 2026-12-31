package metadata

import (
	"context"
	"io"
	"log/slog"
	"net/http"
	"path/filepath"
	"slices"
	"testing"

	"lumiere-server/internal/store"
)

// counted answers nothing useful and counts how often it was asked.
type counted struct {
	n      *int
	status int
}

func (c counted) RoundTrip(r *http.Request) (*http.Response, error) {
	*c.n++
	return answers{status: c.status}.RoundTrip(r)
}

// twoShows is the same show, season, episode and film in two libraries, each with something
// left to look up.
func twoShows(t *testing.T) (*Enricher, *int) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	exec := func(q string, args ...any) {
		if _, err := s.DB.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	for _, l := range []string{"open", "room"} {
		exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?)`, "v-"+l, "f-"+l)
		exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Series', 'Show', 1, ?)`, "show-"+l, "f-"+l)
		exec(`INSERT INTO item (id, type, name, is_folder, library_id, parent_id, index_number) VALUES (?, 'Season', 'Season 1', 1, ?, ?, 1)`,
			"season-"+l, "f-"+l, "show-"+l)
		for _, n := range []string{"1", "2", "3", "4"} {
			exec(`INSERT INTO item (id, type, name, is_folder, library_id, parent_id, series_id, parent_index_number, index_number, path)
				VALUES (?, 'Episode', 'x', 0, ?, ?, ?, 1, ?, ?)`, "ep"+n+"-"+l, "f-"+l, "season-"+l, "show-"+l, n, "/"+l+"/ep"+n+".mkv")
			exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'provider:none', 'x')`, "ep"+n+"-"+l)
		}
		exec(`DELETE FROM item_value WHERE item_id = ?`, "ep1-"+l)
		exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'episode:enriched', '1')`, "ep2-"+l)
		exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Movie', 'Film', 0, ?)`, "film-"+l, "f-"+l)
		exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'provider:Tmdb', '7'), (?, 'provider:Tmdb', '8')`, "show-"+l, "film-"+l)
		exec(`INSERT INTO item (id, type, name, original_title, is_folder, library_id) VALUES (?, 'Movie', 'Only on AniList', 'Another Name', 0, ?)`, "art-"+l, "f-"+l)
		exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'provider:AniList', '9')`, "art-"+l)
		if err := s.SetImage("art-"+l, "Primary", "/x/anilist/art.jpg", "anilist0123456789ab", 0); err != nil {
			t.Fatal(err)
		}
	}
	n := 0
	tmdb := NewTMDB("token")
	tmdb.HTTP = &http.Client{Transport: counted{&n, http.StatusNotFound}}
	return &Enricher{Store: s, TMDB: tmdb, ImageDir: t.TempDir(), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, &n
}

// regression: with "Look up private libraries" off, seven passes went on asking TMDB about
// the titles there that were already matched.
func TestRegressionASkippedLibraryIsNeverLookedUp(t *testing.T) {
	e, asked := twoShows(t)
	list := func() map[string][]string {
		out := map[string][]string{}
		add := func(kind string, err error, ids ...string) {
			if err != nil {
				t.Fatalf("%s: %v", kind, err)
			}
			out[kind] = append(out[kind], ids...)
		}
		countries, err := e.PendingCountries(50)
		add("countries", err)
		for _, p := range countries {
			add("countries", nil, p.ID)
		}
		credits, err := e.PendingCredits(50)
		add("credits", err)
		for _, p := range credits {
			add("credits", nil, p.ID)
		}
		seasons, err := e.PendingSeasons(50)
		add("seasons", err)
		for _, p := range seasons {
			add("seasons", nil, p.ID)
		}
		art, err := e.PendingEpisodeArt(50)
		add("episodes", err)
		for _, b := range art {
			for _, ids := range b.Episodes {
				add("episodes", nil, ids...)
			}
		}
		cast, err := e.PendingEpisodeCredits(50)
		add("episode credits", err)
		for _, b := range cast {
			for _, ids := range b.Episodes {
				add("episode credits", nil, ids...)
			}
		}
		return out
	}
	inRoom := func(ids []string) bool {
		return slices.ContainsFunc(ids, func(id string) bool { return id[len(id)-4:] == "room" })
	}
	inMain := func(ids []string) bool {
		return slices.ContainsFunc(ids, func(id string) bool { return id[len(id)-4:] == "open" })
	}
	for kind, ids := range list() {
		if !inRoom(ids) || !inMain(ids) {
			t.Fatalf("%s: %v with every library looked up; the fixture proves nothing", kind, ids)
		}
	}
	e.SuggestOrders(context.Background(), 50)
	both := *asked
	if both != 2 {
		t.Fatalf("asked for the orders of %d shows, want 2", both)
	}
	e.Store.DB.Exec(`DELETE FROM item_value WHERE kind = 'suggestion:checked'`)

	e.Store.SetMeta(store.MetaLookupSkipped, "v-room")
	for kind, ids := range list() {
		if inRoom(ids) || !inMain(ids) {
			t.Errorf("%s: %v would be asked about with that library skipped", kind, ids)
		}
	}
	*asked = 0
	e.SuggestOrders(context.Background(), 50)
	if *asked != 1 {
		t.Errorf("asked for the orders of %d shows, want only the one in a library looked up", *asked)
	}
}

// regression: the poster retry sent private titles' names to TMDB with their library skipped.
func TestRegressionThePosterRetrySkipsWhatIsNotLookedUp(t *testing.T) {
	e, asked := twoShows(t)
	e.Store.SetMeta("poster_preference", "tmdb")
	if _, n, _ := e.RetryAniListPosters(context.Background()); n != 2 {
		t.Fatalf("asked %d names with every library looked up, want 2", n)
	}
	*asked = 0
	e.Store.SetMeta(store.MetaLookupSkipped, "v-room")
	if _, n, _ := e.RetryAniListPosters(context.Background()); n != 1 || *asked == 0 {
		t.Errorf("asked %d names, want only the film in a library looked up", n)
	}
}

// regression: a show whose orders were asked for while the network was down was marked as
// checked, and never asked about again.
func TestRegressionAnOrderCheckThatFailedIsAskedAgain(t *testing.T) {
	e, asked := twoShows(t)
	e.TMDB.HTTP = &http.Client{Transport: counted{asked, 0}}
	e.SuggestOrders(context.Background(), 50)
	var checked int
	e.Store.DB.QueryRow(`SELECT count(*) FROM item_value WHERE kind = 'suggestion:checked'`).Scan(&checked)
	if checked != 0 {
		t.Fatalf("%d shows marked as checked with no answer", checked)
	}
	if *asked != 1 {
		t.Errorf("asked %d times; one failure ends the pass", *asked)
	}
	e.TMDB.HTTP = &http.Client{Transport: counted{asked, http.StatusNotFound}}
	e.SuggestOrders(context.Background(), 50)
	e.Store.DB.QueryRow(`SELECT count(*) FROM item_value WHERE kind = 'suggestion:checked'`).Scan(&checked)
	if checked != 2 {
		t.Errorf("%d shows checked once TMDB answered, want 2", checked)
	}
}
