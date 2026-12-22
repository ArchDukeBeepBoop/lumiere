package store

import (
	"reflect"
	"sort"
	"testing"
)

// regression: the played, favourite and resumable filters probed every item in
// the library; written as IN they start from the few rows that match, and must
// keep answering exactly as the EXISTS form did.
func TestFiltersAnswerAsTheyDid(t *testing.T) {
	s := testStore(t)
	for _, id := range []string{"a", "b", "c", "d", "e"} {
		if _, err := s.DB.Exec(`INSERT INTO item (id, type, name) VALUES (?, 'Movie', ?)`, id, id); err != nil {
			t.Fatal(err)
		}
	}
	rows := []struct {
		id                string
		played, favourite int
		position          int64
	}{
		{"a", 1, 0, 0},
		{"b", 0, 1, 1200},
		{"c", 1, 1, 0},
		{"d", 0, 0, 0}, // a row with nothing set: matches no filter
	}
	for _, r := range rows {
		if _, err := s.DB.Exec(`INSERT INTO user_data (item_id, played, is_favorite, position_ticks, updated_at)
			VALUES (?, ?, ?, ?, '2026-11-15T00:00:00Z')`, r.id, r.played, r.favourite, r.position); err != nil {
			t.Fatal(err)
		}
	}
	reference := map[string]string{
		"IsPlayed":    `SELECT i.id FROM item i WHERE EXISTS (SELECT 1 FROM user_data u WHERE u.item_id = i.id AND u.played = 1)`,
		"IsFavorite":  `SELECT i.id FROM item i WHERE EXISTS (SELECT 1 FROM user_data u WHERE u.item_id = i.id AND u.is_favorite = 1)`,
		"IsResumable": `SELECT i.id FROM item i WHERE EXISTS (SELECT 1 FROM user_data u WHERE u.item_id = i.id AND u.position_ticks > 0)`,
		"IsUnplayed":  `SELECT i.id FROM item i WHERE NOT EXISTS (SELECT 1 FROM user_data u WHERE u.item_id = i.id AND u.played = 1)`,
	}
	for filter, sql := range reference {
		want := queryIDs(t, s, sql)
		items, _, err := s.Items(Query{Recursive: true, Filters: []string{filter}})
		if err != nil {
			t.Fatal(err)
		}
		got := ids(items)
		sort.Strings(got)
		if !reflect.DeepEqual(got, want) {
			t.Errorf("%s: %v, the EXISTS form gives %v", filter, got, want)
		}
	}
}

func queryIDs(t *testing.T, s *Store, sql string) []string {
	t.Helper()
	rows, err := s.DB.Query(sql)
	if err != nil {
		t.Fatal(err)
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var id string
		rows.Scan(&id)
		out = append(out, id)
	}
	sort.Strings(out)
	return out
}
