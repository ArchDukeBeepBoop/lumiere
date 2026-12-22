package store

import "testing"

// A tag page lists the films and shows that share it — and an episode is
// found by its show's tag, since keywords are kept on the show (level 19).
func TestItemsByTagFindTitlesAndEpisodesThroughTheirShow(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('m', 'Movie', 'Loop Film', 0)`)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('sh', 'Series', 'Loop Show', 1)`)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, series_id) VALUES ('e', 'Episode', 'Ep', 0, 'sh')`)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('x', 'Movie', 'Other', 0)`)
	s.AddTags("m", []string{"Time Loop"})
	s.AddTags("sh", []string{"time loop"})
	s.AddTags("x", []string{"heist"})

	items, _, err := s.Items(Query{Tags: []string{"time loop"}, Types: []string{"Movie", "Series"}, Recursive: true})
	if err != nil || len(items) != 2 {
		t.Fatalf("titles by tag: %d %v", len(items), err)
	}
	eps, _, _ := s.Items(Query{Tags: []string{"TIME LOOP"}, Types: []string{"Episode"}, Recursive: true})
	if len(eps) != 1 || eps[0].ID != "e" {
		t.Fatalf("episode through its show: %v", eps)
	}
	none, _, _ := s.Items(Query{Tags: []string{"time loop", "heist"}, Recursive: true})
	if len(none) != 0 {
		t.Fatal("two tags must both be held")
	}
}
