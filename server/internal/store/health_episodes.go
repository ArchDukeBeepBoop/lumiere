package store

import (
	"cmp"
	"fmt"
	"slices"
)

type numberedFile struct {
	id, series, show, name string
	season, number         int
	ticks, size            int64
}

// duplicateEpisodes finds episodes held in two releases: one number of one show, in files of
// about the same length. 219 of them, 75 GB, on 2026-12-28, and no page said so. The length
// tells a second release from two episodes given one number. The same file twice is left to
// duplicateCopies.
func (s *Store) duplicateEpisodes() (HealthIssue, error) {
	issue := HealthIssue{Kind: "DuplicateEpisodes", Samples: []HealthSample{}}
	rows, err := s.DB.Query(`
		SELECT e.id, e.series_id, COALESCE(w.name, e.series_name, ''), e.name, COALESCE(e.parent_index_number, -1),
		       e.index_number, e.runtime_ticks, COALESCE(e.size, 0)
		FROM item e LEFT JOIN item w ON w.id = e.series_id JOIN (
			SELECT series_id AS show, parent_index_number AS season, index_number AS number FROM item
			WHERE type = 'Episode' AND extra_type IS NULL AND is_folder = 0 AND series_id IS NOT NULL
			  AND index_number IS NOT NULL AND COALESCE(runtime_ticks, 0) > 0 AND COALESCE(path, '') <> ''
			GROUP BY 1, 2, 3 HAVING count(*) > 1
		) d ON d.show = e.series_id AND d.season IS e.parent_index_number AND d.number = e.index_number
		WHERE e.type = 'Episode' AND e.extra_type IS NULL AND e.is_folder = 0
		  AND COALESCE(e.runtime_ticks, 0) > 0 AND COALESCE(e.path, '') <> ''`)
	if err != nil {
		return issue, err
	}
	defer rows.Close()
	var files []numberedFile
	for rows.Next() {
		var f numberedFile
		if err := rows.Scan(&f.id, &f.series, &f.show, &f.name, &f.season, &f.number, &f.ticks, &f.size); err != nil {
			return issue, err
		}
		files = append(files, f)
	}
	if err := rows.Err(); err != nil {
		return issue, err
	}
	releases := sameEpisode(files)
	var ids []string
	for _, r := range releases {
		for _, f := range r {
			ids = append(ids, f.id)
		}
	}
	copies, err := s.copyDetails(ids)
	if err != nil {
		return issue, err
	}
	for _, r := range releases {
		// The largest first, and the finding under an id that does not follow the sizes, so
		// that one ignored stays ignored.
		slices.SortFunc(r, func(a, b numberedFile) int { return cmp.Or(cmp.Compare(b.size, a.size), cmp.Compare(a.id, b.id)) })
		sample := HealthSample{ID: slices.MinFunc(r, func(a, b numberedFile) int { return cmp.Compare(a.id, b.id) }).id}
		at := fmt.Sprintf("E%02d", r[0].number)
		if r[0].season >= 0 {
			at = fmt.Sprintf("S%02d", r[0].season) + at
		}
		sample.Name = fmt.Sprintf("%s — %s %s", r[0].show, at, r[0].name)
		for _, f := range r {
			sample.Parts = append(sample.Parts, copies[f.id].part(f.id))
		}
		issue.Samples = append(issue.Samples, sample)
	}
	return issue, nil
}

// sameEpisode groups the files that are one episode, in the order of the shows.
func sameEpisode(files []numberedFile) [][]numberedFile {
	slices.SortFunc(files, func(a, b numberedFile) int {
		return cmp.Or(cmp.Compare(a.show, b.show), cmp.Compare(a.series, b.series), cmp.Compare(a.season, b.season),
			cmp.Compare(a.number, b.number), cmp.Compare(a.ticks, b.ticks), cmp.Compare(a.id, b.id))
	})
	var out [][]numberedFile
	for i := 0; i < len(files); {
		first, j := files[i], i+1
		for j < len(files) && files[j].series == first.series && files[j].season == first.season &&
			files[j].number == first.number && files[j].ticks-first.ticks <= first.ticks*3/100 {
			j++
		}
		same := files[i:j]
		if slices.ContainsFunc(same, func(f numberedFile) bool { return f.size != first.size || f.ticks != first.ticks }) {
			out = append(out, same)
		}
		i = j
	}
	return out
}
