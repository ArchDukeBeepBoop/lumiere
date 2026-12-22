package metadata

import (
	"context"
	"io"
	"net/http"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

type answers struct{ status int }

func (a answers) RoundTrip(*http.Request) (*http.Response, error) {
	if a.status == 0 {
		return nil, context.DeadlineExceeded
	}
	return &http.Response{StatusCode: a.status, Status: http.StatusText(a.status),
		Body: io.NopCloser(strings.NewReader("{}")), Header: http.Header{}}, nil
}

func asked(t *testing.T, s *store.Store, id string) bool {
	t.Helper()
	var n int
	s.DB.QueryRow(`SELECT count(*) FROM item_value WHERE item_id = ? AND kind = 'provider:none'`, id).Scan(&n)
	return n > 0
}

// regression: the same missing artwork was asked for every five minutes.
//
// TMDB answers 404 for a season it does not have — Justice League season 5,
// asked 156 times in three and a half hours, among 5,517 such lookups. A 404
// came back as an error, and errors are retried; but it is an answer, and it
// is recorded like "no separate poster" is. A timeout is still no answer.
func TestASeasonTMDBDoesNotHaveIsNotAskedForAgain(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	tmdb := NewTMDB("0123456789abcdef0123456789abcdef")
	e := &Enricher{Store: s, TMDB: tmdb}

	tmdb.HTTP = &http.Client{Transport: answers{status: http.StatusNotFound}}
	if _, err := e.EnrichSeason(context.Background(), PendingSeason{ID: "season5", Number: 5, TmdbID: "1618"}); err != nil {
		t.Errorf("a 404 is an answer, not a failure: %v", err)
	}
	if !asked(t, s, "season5") {
		t.Error("the season TMDB does not have would be asked for again")
	}
	batch := SeasonBatch{SeriesName: "Justice League", TmdbID: "1618", Season: 5,
		Episodes: map[int][]string{1: {"ep1"}, 2: {"ep2"}}}
	if _, err := e.EnrichEpisodes(context.Background(), batch); err != nil {
		t.Errorf("a 404 is an answer for the episodes too: %v", err)
	}
	if !asked(t, s, "ep1") || !asked(t, s, "ep2") {
		t.Error("episodes of a season TMDB does not have would be asked for again")
	}

	// No answer is not "nothing": a timeout leaves it to be asked again.
	tmdb.HTTP = &http.Client{Transport: answers{}}
	if _, err := e.EnrichSeason(context.Background(), PendingSeason{ID: "season6", Number: 6, TmdbID: "1618"}); err == nil {
		t.Error("a timeout must stay an error")
	}
	if asked(t, s, "season6") {
		t.Error("a timeout was recorded as an answer; the season would never be asked for again")
	}
}

// regression: files sharing an episode number were answered for one a pass.
//
// The batch held one item per number, so six files all read as "episode 4"
// (Midori Kyoushi 4, whose title's digit was taken for the number) needed six
// passes — a two-minute pass of full CPU every five minutes, for 914 such
// files. Every file in the batch gets its answer in the one pass.
func TestFilesSharingANumberAreAllAnsweredInOnePass(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1)`)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('show', 'provider:Tmdb', '97038')`)
	for _, id := range []string{"a", "b", "c"} {
		s.DB.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, is_folder)
			VALUES (?, 'Episode', ?, 'show', 0, 4, 0)`, id, id)
	}
	tmdb := NewTMDB("0123456789abcdef0123456789abcdef")
	tmdb.HTTP = &http.Client{Transport: answers{status: http.StatusNotFound}}
	e := &Enricher{Store: s, TMDB: tmdb}

	batches, err := e.PendingEpisodeArt(100)
	if err != nil || len(batches) != 1 {
		t.Fatalf("batches %d, %v", len(batches), err)
	}
	if got := len(batches[0].Episodes[4]); got != 3 {
		t.Fatalf("the batch holds %d of the three files numbered 4", got)
	}
	if _, err := e.EnrichEpisodes(context.Background(), batches[0]); err != nil {
		t.Fatal(err)
	}
	if left, _ := e.PendingEpisodeArt(100); len(left) != 0 {
		t.Errorf("%d batches still pending after one pass; each is another pass", len(left))
	}
}
