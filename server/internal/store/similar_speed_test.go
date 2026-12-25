package store

import (
	"fmt"
	"strings"
	"testing"
)

func planOf(t *testing.T, s *Store, query string, args ...any) string {
	t.Helper()
	rows, err := s.DB.Query("EXPLAIN QUERY PLAN "+query, args...)
	if err != nil {
		t.Fatal(err)
	}
	defer rows.Close()
	var plan []string
	for rows.Next() {
		var id, parent, unused int
		var detail string
		if err := rows.Scan(&id, &parent, &unused, &detail); err != nil {
			t.Fatal(err)
		}
		plan = append(plan, detail)
	}
	return strings.Join(plan, "\n")
}

// regression: every page opened read all 378,725 credits and 86,000 genre
// values to find twelve related titles, half a second each (2026-12-24).
func TestRegressionSimilarReadsNoWholeTable(t *testing.T) {
	s := similarFixture(t)
	plan := planOf(t, s, fmt.Sprintf(similarQuery, itemColumns), "monster", 12)
	for _, line := range strings.Split(plan, "\n") {
		for _, table := range []string{"SCAN p", "SCAN v", "SCAN n", "SCAN person", "SCAN item_value", "SCAN i"} {
			if line == table || strings.HasPrefix(line, table+" ") {
				t.Errorf("reads a whole table: %s\n%s", line, plan)
			}
		}
	}
	// Genres are shared by half the library: looked up from the titles that
	// could be shown, never from every row that has the genre.
	if !strings.Contains(plan, "MATERIALIZE cand") || !strings.Contains(plan, "SCAN c\nSEARCH m") {
		t.Errorf("rows that could never be shown are scored:\n%s", plan)
	}
	if !strings.Contains(plan, "person_by_person") {
		t.Errorf("a person's other titles are not found by index:\n%s", plan)
	}
}

// Extras, other kinds and other libraries stay out now that they are left out
// before the scoring rather than after it.
func TestSimilarKeepsToItsKindAndLibrary(t *testing.T) {
	s := similarFixture(t)
	add := func(id, kind, library string, extra any) {
		s.DB.Exec(`INSERT INTO item (id, type, name, library_id, is_folder, extra_type) VALUES (?, ?, ?, ?, 0, ?)`, id, kind, id, library, extra)
		s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'genre', 'Horror')`, id)
	}
	add("show", "Series", "lib", nil)
	add("elsewhere", "Movie", "other", nil)
	add("trailer", "Movie", "lib", "Trailer")
	items, err := s.Similar("monster", 50)
	if err != nil {
		t.Fatal(err)
	}
	for _, it := range items {
		switch it.ID {
		case "show", "elsewhere", "trailer", "monster":
			t.Errorf("%s has no place in the row", it.ID)
		}
	}
	if len(items) != 2 {
		t.Errorf("got %d titles, want kaiju and slasher", len(items))
	}
}
