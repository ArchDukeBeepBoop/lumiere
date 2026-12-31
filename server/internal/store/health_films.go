package store

import (
	"cmp"
	"fmt"
	"sort"
)

// duplicateFilms: the same film twice in one library — a second copy, an
// upgrade that never replaced the original, or parts that should be one item.
// One sample per film; its parts are the copies, each described the way the
// choice is made — resolution, codec, range, size, audio and subtitle tracks —
// so the worse one can be hidden without opening either.
func (s *Store) duplicateFilms() (HealthIssue, error) {
	issue := HealthIssue{Kind: "DuplicateFilms", Samples: []HealthSample{}}
	// Two steps, not one: the single query joined every film to its streams
	// and to every other film, and SQLite planned it at 22 seconds on this
	// library. The grouped query finds the handful of duplicates; the details
	// are read for those alone.
	ids, err := s.duplicateFilmIDs()
	if err != nil || len(ids) == 0 {
		return issue, err
	}
	copies, err := s.copyDetails(ids)
	if err != nil {
		return issue, err
	}
	sort.Slice(ids, func(i, j int) bool {
		a, b := copies[ids[i]], copies[ids[j]]
		return cmp.Or(cmp.Compare(a.name, b.name), cmp.Compare(a.year, b.year),
			cmp.Compare(a.library, b.library), cmp.Compare(b.Size, a.Size), cmp.Compare(ids[i], ids[j])) < 0
	})
	index := map[string]int{}
	for _, id := range ids {
		c := copies[id]
		key := fmt.Sprintf("%s|%d|%s", c.name, c.year, c.library)
		at, ok := index[key]
		if !ok {
			label := c.name
			if c.year > 0 {
				label = fmt.Sprintf("%s (%d)", c.name, c.year)
			}
			issue.Samples = append(issue.Samples, HealthSample{ID: id, Name: label, Path: c.Folder})
			at = len(issue.Samples) - 1
			index[key] = at
		}
		issue.Samples[at].Parts = append(issue.Samples[at].Parts, c.part(id))
	}
	return issue, nil
}

// duplicateFilmIDs: every film sharing its name, year and library with
// another. One grouped pass over the films.
func (s *Store) duplicateFilmIDs() ([]string, error) {
	rows, err := s.DB.Query(`
		SELECT m.id FROM item m JOIN (
			SELECT name, COALESCE(production_year, 0) AS y, COALESCE(library_id, '') AS l
			FROM item WHERE type = 'Movie' AND extra_type IS NULL
			GROUP BY name, y, l HAVING count(*) > 1
		) d ON d.name = m.name AND d.y = COALESCE(m.production_year, 0) AND d.l = COALESCE(m.library_id, '')
		WHERE m.type = 'Movie' AND m.extra_type IS NULL`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var ids []string
	for rows.Next() {
		var id string
		rows.Scan(&id)
		ids = append(ids, id)
	}
	return ids, rows.Err()
}
