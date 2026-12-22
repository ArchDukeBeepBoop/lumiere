package metadata

import (
	"context"
	"io"
	"log/slog"
	"net/http"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// seasonJSON answers every request with one TMDB season: episode 1 has a guest
// star, a director, a writer and a grip; episode 2 is titled as episode 3's file
// is, which is how a shifted numbering shows itself.
type seasonJSON struct{}

func (seasonJSON) RoundTrip(*http.Request) (*http.Response, error) {
	body := `{"episodes":[
	  {"episode_number":1,"name":"Pilot",
	   "guest_stars":[{"id":7,"name":"Guest Person","character":"The Mayor","order":0}],
	   "crew":[{"id":9,"name":"Ep Director","job":"Director"},
	           {"id":10,"name":"Ep Writer","job":"Writer"},
	           {"id":11,"name":"Some Grip","job":"Key Grip"}]},
	  {"episode_number":2,"name":"The Real Third",
	   "guest_stars":[{"id":8,"name":"Wrong Guest","character":"Nobody","order":0}],
	   "crew":[{"id":12,"name":"Wrong Director","job":"Director"}]}]}`
	return &http.Response{StatusCode: 200, Status: "200 OK", Header: http.Header{},
		Body: io.NopCloser(strings.NewReader(body))}, nil
}

func creditsFixture(t *testing.T) (*store.Store, *Enricher) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('show', 'provider:Tmdb', '100')`,
		`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder)
		 VALUES ('e1', 'Episode', 'Pilot', 'show', 1, 1, '/m/Show/Show - 1x01 - Pilot.mkv', 0)`,
		`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder)
		 VALUES ('e2', 'Episode', 'Second', 'show', 1, 2, '/m/Show/Show - 1x02 - Second.mkv', 0)`,
		`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder)
		 VALUES ('e3', 'Episode', 'The Real Third', 'show', 1, 3, '/m/Show/Show - 1x03 - The Real Third.mkv', 0)`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	tmdb := NewTMDB("0123456789abcdef0123456789abcdef")
	tmdb.HTTP = &http.Client{Transport: seasonJSON{}}
	return s, &Enricher{Store: s, TMDB: tmdb, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
}

func credited(t *testing.T, s *store.Store, item string) map[string]string {
	t.Helper()
	rows, err := s.DB.Query(`SELECT type, name FROM person WHERE item_id = ?`, item)
	if err != nil {
		t.Fatal(err)
	}
	defer rows.Close()
	out := map[string]string{}
	for rows.Next() {
		var kind, name string
		rows.Scan(&kind, &name)
		out[name] = kind
	}
	return out
}

// regression: short appearances were nowhere — no episode had a credit.
//
// The server kept credits only for films and shows, so a guest star's episode
// or the director of one episode reached no person page and no episode's Cast
// & Crew. TMDB sends each episode's guest stars and crew in the season answer
// the naming pass already fetches; they are kept now.
func TestAnEpisodeKeepsItsGuestStarsAndCrew(t *testing.T) {
	s, e := creditsFixture(t)
	batches, err := e.PendingEpisodeArt(10)
	if err != nil || len(batches) != 1 {
		t.Fatalf("batches %v, %v", batches, err)
	}
	if _, err := e.EnrichEpisodes(context.Background(), batches[0]); err != nil {
		t.Fatal(err)
	}
	got := credited(t, s, "e1")
	if got["Guest Person"] != "GuestStar" || got["Ep Director"] != "Director" || got["Ep Writer"] != "Writer" {
		t.Errorf("episode 1's credits = %v, want the guest star, the director and the writer", got)
	}
	if _, kept := got["Some Grip"]; kept {
		t.Error("a key grip was credited; only the jobs worth a credit are kept")
	}
	// Episode 2's TMDB entry is titled as episode 3's file is: TMDB counts this
	// season differently, so its guest star and director belong to another file.
	if wrong := credited(t, s, "e2"); len(wrong) != 0 {
		t.Errorf("a shifted episode took another episode's credits: %v", wrong)
	}
}

// Episodes the pass had already looked up before credits were kept are asked
// once more, for their credits only, and then never again.
func TestEpisodesLookedUpBeforeCreditsGetThemOnce(t *testing.T) {
	s, e := creditsFixture(t)
	for _, id := range []string{"e1", "e2", "e3"} {
		s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'episode:enriched', 'x')`, id)
	}
	pending, err := e.PendingEpisodeCredits(10)
	if err != nil || len(pending) != 1 {
		t.Fatalf("pending %v, %v; want one season", pending, err)
	}
	if _, err := e.EnrichEpisodeCredits(context.Background(), pending[0]); err != nil {
		t.Fatal(err)
	}
	if got := credited(t, s, "e1"); got["Ep Director"] != "Director" {
		t.Errorf("an episode looked up earlier did not get its credits: %v", got)
	}
	if again, _ := e.PendingEpisodeCredits(10); len(again) != 0 {
		t.Errorf("%d seasons still pending after their credits were asked for", len(again))
	}
}
