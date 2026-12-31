package metadata

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// productionOrder answers as TMDB does for As a Reincarnated Aristocrat: one
// other order, Seasons (Production), of an empty Specials and three twelves.
type productionOrder struct{ asked *int }

func (p productionOrder) RoundTrip(r *http.Request) (*http.Response, error) {
	*p.asked++
	body := `{"results":[{"id":"prod","name":"Seasons (Production)","group_count":4,"episode_count":36,"type":6}]}`
	if strings.Contains(r.URL.Path, "/episode_group/") {
		parts := []string{`{"order":0,"episodes":[]}`}
		for part := 1; part <= 3; part++ {
			episodes := make([]string, 12)
			for i := range episodes {
				episodes[i] = fmt.Sprintf(`{"order":%d}`, i)
			}
			parts = append(parts, fmt.Sprintf(`{"order":%d,"episodes":[%s]}`, part, strings.Join(episodes, ",")))
		}
		body = `{"groups":[` + strings.Join(parts, ",") + `]}`
	}
	return &http.Response{StatusCode: 200, Status: "200 OK", Header: http.Header{},
		Body: io.NopCloser(strings.NewReader(body))}, nil
}

// airingShow is the show as its folders now have it: 12, 12 and the 8 of
// season 3 aired so far, titled from its files' tags, TMDB having nothing for
// seasons 2 and 3 under its own order — and checked once, on 25 October.
func airingShow(t *testing.T, checked string) (*Enricher, *int) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('ars', 'Series', 'As a Reincarnated Aristocrat', 1)`)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('ars', 'provider:Tmdb', '237150'), ('ars', 'suggestion:checked', ?)`, checked)
	for season, count := range map[int]int{1: 12, 2: 12, 3: 8} {
		for e := 1; e <= count; e++ {
			id := fmt.Sprintf("s%de%d", season, e)
			s.DB.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder)
				VALUES (?, 'Episode', 'Headman', 'ars', ?, ?, ?, 0)`, id, season, e, fmt.Sprintf("/a/Aristocrat/Season %d/%s.mkv", season, id))
			if season > 1 {
				s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'provider:none', 'x')`, id)
			}
		}
	}
	asked := 0
	tmdb := NewTMDB("token")
	tmdb.HTTP = &http.Client{Transport: productionOrder{&asked}}
	return &Enricher{Store: s, TMDB: tmdb, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, &asked
}

func TestOrderSuggestions(t *testing.T) {
	t.Run("regression: a show checked before its seasons fit is checked again once they do", func(t *testing.T) {
		e, _ := airingShow(t, "2026-10-25T09:28:30Z")
		if n := e.SuggestOrders(context.Background(), 10); n != 1 {
			t.Fatalf("suggested %d, want Seasons (Production) for the show", n)
		}
		var suggestion, checked string
		e.Store.DB.QueryRow(`SELECT value FROM item_value WHERE item_id = 'ars' AND kind = 'tmdb:suggestedgroup'`).Scan(&suggestion)
		e.Store.DB.QueryRow(`SELECT value FROM item_value WHERE item_id = 'ars' AND kind = 'suggestion:checked'`).Scan(&checked)
		if suggestion != "prod\tSeasons (Production)" || !strings.HasSuffix(checked, "\t1:12,2:12,3:8") {
			t.Errorf("suggested %q, checked %q", suggestion, checked)
		}
	})

	t.Run("a show checked with the seasons it has now is not asked about again", func(t *testing.T) {
		e, asked := airingShow(t, "2026-11-20T10:00:00Z\t1:12,2:12,3:8")
		if n := e.SuggestOrders(context.Background(), 10); n != 0 || *asked != 0 {
			t.Errorf("suggested %d after %d requests; nothing changed since it was checked", n, *asked)
		}
	})
}

// regression: seasons that could not be read were a show with none, and it was marked as
// looked at, with nothing to suggest.
func TestRegressionSeasonsThatCouldNotBeReadSuggestNothing(t *testing.T) {
	e, asked := airingShow(t, "")
	e.Store.DB.Exec(`DELETE FROM item_value WHERE kind = 'suggestion:checked'`)
	e.Store.DB.Exec(`UPDATE item SET parent_index_number = 'damaged' WHERE id = 's1e1'`)
	if n := e.SuggestOrders(context.Background(), 10); n != 0 || *asked != 0 {
		t.Errorf("suggested %d after %d requests", n, *asked)
	}
	if checked, _ := e.Store.ItemValue("ars", "suggestion:checked"); checked != "" {
		t.Errorf("marked as looked at: %q", checked)
	}
}

func TestSeasonShape(t *testing.T) {
	if got := SeasonShape(map[int]int{3: 8, 1: 12, 0: 2, 2: 12}); got != "0:2,1:12,2:12,3:8" {
		t.Errorf("shape = %q", got)
	}
}
