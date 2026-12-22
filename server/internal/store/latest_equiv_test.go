package store

import (
	"fmt"
	"reflect"
	"testing"
)

// latestReferenceQuery is Latest as first written: one ROW_NUMBER over every
// item in the library. Kept to prove the faster walk gives the same rows.
const latestReferenceQuery = `
SELECT %s FROM item i
WHERE i.id IN (
    SELECT id FROM (
        SELECT id,
               ROW_NUMBER() OVER (
                   PARTITION BY COALESCE(series_id, id)
                   ORDER BY date_created DESC, id
               ) AS rank
        FROM item
        WHERE type IN ('Episode','Movie','Series','Video','MusicAlbum')
          AND extra_type IS NULL
          %s
    ) WHERE rank = 1
)
ORDER BY i.date_created DESC, i.id
LIMIT ?`

// regression: Latest took a second per library, and the faster walk must not
// change which rows it returns or their order.
func TestLatestGivesTheSameRowsInTheSameOrder(t *testing.T) {
	s := testStore(t)
	add := func(id, typ, series, library, created string) {
		var seriesID any
		if series != "" {
			seriesID = series
		}
		if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, series_id, library_id, date_created)
			VALUES (?, ?, ?, ?, ?, ?)`, id, typ, id, seriesID, library, created); err != nil {
			t.Fatal(err)
		}
	}
	add("s1e1", "Episode", "s1", "anime", "2026-01-01")
	add("s1e2", "Episode", "s1", "anime", "2026-03-01")
	add("s2e1", "Episode", "s2", "anime", "2026-02-01")
	add("s2e2", "Episode", "s2", "anime", "2026-02-01") // a tie with its sibling
	add("m1", "Movie", "", "films", "2026-02-15")
	add("m2", "Movie", "", "films", "")
	add("v1", "Video", "", "anime", "2026-04-01")
	add("s3e1", "Episode", "s3", "anime", "2025-12-31")
	if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, library_id, date_created, extra_type)
		VALUES ('x1', 'Video', 'x1', 'anime', '2026-05-01', 'trailer')`); err != nil {
		t.Fatal(err)
	}
	for _, scope := range [][]string{nil, {"anime"}, {"films"}, {"anime", "films"}} {
		for _, limit := range []int{1, 2, 3, 20} {
			filter := ""
			args := []any{}
			if len(scope) > 0 {
				filter = "AND library_id IN (" + placeholders(len(scope)) + ")"
				for _, id := range scope {
					args = append(args, id)
				}
			}
			want, err := s.queryItems(fmt.Sprintf(latestReferenceQuery, itemColumns, filter), append(args, limit)...)
			if err != nil {
				t.Fatal(err)
			}
			got, err := s.Latest(scope, limit)
			if err != nil {
				t.Fatal(err)
			}
			if !reflect.DeepEqual(ids(got), ids(want)) {
				t.Errorf("scope %v limit %d: latest %v, the original rule says %v", scope, limit, ids(got), ids(want))
			}
		}
	}
}
