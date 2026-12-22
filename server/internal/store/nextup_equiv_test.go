package store

import (
	"fmt"
	"reflect"
	"sort"
	"testing"
)

// nextUpReferenceQuery is Next Up as first written: correct, and scanning every
// episode in the library. Kept to prove the faster form gives the same answer.
const nextUpReferenceQuery = `
WITH watched AS (
    SELECT e.series_id,
           MAX(COALESCE(e.parent_index_number, 0) * 100000
               + COALESCE(e.index_number, 0)) AS furthest,
           MAX(u.last_played) AS last_played
    FROM item e
    JOIN user_data u ON u.item_id = e.id AND u.played = 1
    WHERE e.type = 'Episode' AND e.series_id IS NOT NULL
      AND COALESCE(e.parent_index_number, 1) <> 0
    GROUP BY e.series_id
)
SELECT %s FROM item i
JOIN watched w ON w.series_id = i.series_id
LEFT JOIN user_data u ON u.item_id = i.id
WHERE i.type = 'Episode'
  AND i.extra_type IS NULL
  -- Specials are never "next": an OVA is a choice, and the loose files the
  -- repair files as Specials would otherwise jump ahead of season one.
  AND COALESCE(i.parent_index_number, 1) <> 0
  AND COALESCE(u.played, 0) = 0
  AND (COALESCE(i.parent_index_number, 0) * 100000
       + COALESCE(i.index_number, 0)) > w.furthest
  AND NOT EXISTS (
      SELECT 1 FROM item earlier
      LEFT JOIN user_data eu ON eu.item_id = earlier.id
      WHERE earlier.series_id = i.series_id
        AND earlier.type = 'Episode'
        AND earlier.extra_type IS NULL
        AND COALESCE(eu.played, 0) = 0
        AND (COALESCE(earlier.parent_index_number, 0) * 100000
             + COALESCE(earlier.index_number, 0)) > w.furthest
        AND (COALESCE(earlier.parent_index_number, 0) * 100000
             + COALESCE(earlier.index_number, 0))
            < (COALESCE(i.parent_index_number, 0) * 100000
               + COALESCE(i.index_number, 0))
  )
  %s
ORDER BY w.last_played DESC
LIMIT ?`

// regression: Next Up took up to sixteen seconds, and the faster form must not
// change what it answers.
//
// Every shape that decided Next Up before is here: a show watched part-way, one
// watched to its end, specials watched and unwatched, two files sharing an
// episode number, a gap where an episode is missing, a season with no number,
// an extra, and a show never started.
func TestNextUpRewriteGivesTheSameAnswer(t *testing.T) {
	s := testStore(t)
	add := func(id, series string, season, number int, played bool) {
		addEpisode(t, s, id, series, season, number, played)
	}
	add("a1", "partway", 1, 1, true)
	add("a2", "partway", 1, 2, true)
	add("a3", "partway", 1, 3, false)
	add("a4", "partway", 1, 4, false)
	add("b1", "finished", 1, 1, true)
	add("b2", "finished", 1, 2, true)
	add("c0", "specials", 0, 1, true)
	add("c1", "specials", 1, 1, true)
	add("c2", "specials", 0, 2, false)
	add("c3", "specials", 1, 2, false)
	add("d1", "twins", 1, 1, true)
	add("d2a", "twins", 1, 2, false)
	add("d2b", "twins", 1, 2, false)
	add("e1", "gap", 1, 1, true)
	add("e5", "gap", 1, 5, false)
	add("f1", "nextseason", 1, 1, true)
	add("f2", "nextseason", 2, 1, false)
	add("g1", "unstarted", 1, 1, false)
	if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, series_id, index_number) VALUES ('h1', 'Episode', 'h1', 'noseason', 1), ('h2', 'Episode', 'h2', 'noseason', 2)`); err != nil {
		t.Fatal(err)
	}
	s.DB.Exec(`INSERT INTO user_data (item_id, played, updated_at, last_played) VALUES ('h1', 1, '2026-09-02T00:00:00Z', '2026-09-02T00:00:00Z')`)
	if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, extra_type) VALUES ('x1', 'Episode', 'x1', 'partway', 1, 3, 'trailer')`); err != nil {
		t.Fatal(err)
	}

	for _, series := range []string{"", "partway", "twins"} {
		filter := ""
		args := []any{}
		if series != "" {
			filter = "AND i.series_id = ?"
			args = append(args, series)
		}
		want, err := s.queryItems(fmt.Sprintf(nextUpReferenceQuery, itemColumns, filter), append(args, 100)...)
		if err != nil {
			t.Fatal(err)
		}
		got, err := s.nextUpQuery(series, 100)
		if err != nil {
			t.Fatal(err)
		}
		w, g := ids(want), ids(got)
		sort.Strings(w)
		sort.Strings(g)
		if !reflect.DeepEqual(w, g) {
			t.Errorf("series %q: next up %v, the original rule says %v", series, g, w)
		}
	}
}
