package trial

import (
	"encoding/json"
	"os"
	"testing"
	"time"

	"lumiere-server/internal/store"
)

// TestFactsOfARealLibrary times the filter bar's data and the ratings worked
// out from episodes, on a copy. See TestSpeedOfTheSlowQuestions.
func TestFactsOfARealLibrary(t *testing.T) {
	dir := os.Getenv("LUMIERE_SPEED_DIR")
	if dir == "" {
		t.Skip("set LUMIERE_SPEED_DIR to a folder holding a copied library.db")
	}
	s, err := store.Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	unrated := func(when string) {
		rows, _ := s.DB.Query(`SELECT type, count(*), sum(COALESCE(community_rating, 0) <= 0) FROM item
			WHERE extra_type IS NULL AND type IN ('Movie','Series','Season','Episode','BoxSet','Video') GROUP BY 1`)
		defer rows.Close()
		for rows.Next() {
			var kind string
			var n, none int
			rows.Scan(&kind, &n, &none)
			t.Logf("→ %s: %-8s %6d, unrated %6d", when, kind, n, none)
		}
	}
	unrated("before")
	start := time.Now()
	if err := s.SettleRatings(); err != nil {
		t.Fatal(err)
	}
	t.Logf("→ ratings settled in %s", time.Since(start).Round(time.Millisecond))
	unrated("after")
	start = time.Now()
	facts, err := s.Facts()
	if err != nil {
		t.Fatal(err)
	}
	body, _ := json.Marshal(facts)
	t.Logf("→ facts in %s, %d KB, %d titles, %d tags", time.Since(start).Round(time.Millisecond), len(body)/1024, len(facts.Items), len(facts.Tags))
	targets, _ := s.StandingTargets(time.Now().Add(-time.Hour))
	t.Logf("→ %d titles to ask about", len(targets))
}
