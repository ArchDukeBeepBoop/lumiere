package trial

import (
	"os"
	"sort"
	"testing"
	"time"

	"lumiere-server/internal/store"
)

// TestSpeedOfTheSlowQuestions times what the request log shows as slow, on a
// copy of a real library. The folder must be a copy: opening it can migrate it.
//
//	LUMIERE_SPEED_DIR=<folder holding a copied library.db> \
//	    go test ./internal/trial -run Speed -v -count=1
func TestSpeedOfTheSlowQuestions(t *testing.T) {
	dir := os.Getenv("LUMIERE_SPEED_DIR")
	if dir == "" {
		t.Skip("set LUMIERE_SPEED_DIR to a folder holding a copied library.db")
	}
	s, err := store.Open(dir)
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()

	var titles []string
	rows, err := s.DB.Query(`SELECT id FROM item WHERE type IN ('Series', 'Movie') AND extra_type IS NULL ORDER BY id LIMIT 24`)
	if err != nil {
		t.Fatal(err)
	}
	for rows.Next() {
		var id string
		rows.Scan(&id)
		titles = append(titles, id)
	}
	rows.Close()

	library := ""
	s.DB.QueryRow(`SELECT library_id FROM item WHERE type = 'Series' GROUP BY library_id ORDER BY COUNT(*) DESC LIMIT 1`).Scan(&library)

	time1 := func(name string, times int, ask func(int) error) {
		var took []time.Duration
		for n := range times {
			start := time.Now()
			if err := ask(n); err != nil {
				t.Fatalf("%s: %v", name, err)
			}
			took = append(took, time.Since(start))
		}
		sort.Slice(took, func(a, b int) bool { return took[a] < took[b] })
		t.Logf("→ %-28s median %6s  worst %6s", name,
			took[len(took)/2].Round(time.Millisecond), took[len(took)-1].Round(time.Millisecond))
	}
	time1("Similar", len(titles), func(n int) error { _, err := s.Similar(titles[n], 48); return err })
	time1("Health", 3, func(int) error { _, err := s.Health(); return err })
	time1("NextUp", 3, func(int) error { _, err := s.NextUp("", 100); return err })
	time1("Resume", 3, func(int) error { _, err := s.Resume(true, 100); return err })
	time1("Latest", 3, func(int) error { _, err := s.Latest([]string{library}, 50); return err })
	page := func(name string, q store.Query) {
		time1("Items, "+name, 3, func(int) error { _, _, err := s.Items(q); return err })
	}
	page("a sync page", store.Query{Recursive: true, ParentID: library, SortBy: []string{"SortName"}, Limit: 200, StartIndex: 400, ExcludeExtras: true})
	page("a sync page of episodes", store.Query{Recursive: true, ParentID: library, Types: []string{"Episode"}, SortBy: []string{"SortName"}, Limit: 200, StartIndex: 400, ExcludeExtras: true})
	page("a sync, newest first", store.Query{Recursive: true, ParentID: library, Types: []string{"Series", "Season", "Episode"}, SortBy: []string{"DateCreated"}, Descending: true, Limit: 200, ExcludeExtras: true})
	page("newest episodes", store.Query{Recursive: true, Types: []string{"Episode"}, SortBy: []string{"DateCreated"}, Descending: true, Limit: 200, ExcludeExtras: true})
	page("one genre", store.Query{Recursive: true, Types: []string{"Movie", "Series"}, Genres: []string{"Drama"}, SortBy: []string{"SortName"}, Limit: 100, ExcludeExtras: true})
	page("favourites", store.Query{Recursive: true, Filters: []string{"IsFavorite"}, Limit: 200, ExcludeExtras: true})
	page("a search", store.Query{Recursive: true, SearchTerm: "night", Limit: 50, ExcludeExtras: true})
	page("albums", store.Query{Recursive: true, Types: []string{"MusicAlbum"}, SortBy: []string{"SortName"}, Limit: 200, ExcludeExtras: true})
	page("ids", store.Query{IDs: titles, ExcludeExtras: true})
}
