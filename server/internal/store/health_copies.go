package store

import (
	"fmt"
	"path/filepath"
	"strings"
)

// duplicateCopies finds videos that are the same file twice: the same size to
// the byte and the same running time. Films are left to duplicateFilms, which
// matches them by title; this is for everything named after its file — home
// video, clips, episodes — where two copies have different names. 11 copies,
// 7 GB, in the private libraries alone on 2026-12-14. Nothing is removed here:
// the app offers Move to Trash on each copy.
func (s *Store) duplicateCopies() (HealthIssue, error) {
	issue := HealthIssue{Kind: "DuplicateCopies", Samples: []HealthSample{}}
	rows, err := s.DB.Query(`
		SELECT i.id, i.name, COALESCE(i.path, ''), i.size, i.runtime_ticks
		FROM item i JOIN (
			SELECT size, runtime_ticks FROM item
			WHERE type IN ('Video', 'Episode') AND is_folder = 0 AND extra_type IS NULL
			  AND COALESCE(size, 0) > 0 AND COALESCE(runtime_ticks, 0) > 0
			GROUP BY size, runtime_ticks HAVING count(*) > 1
		) d ON d.size = i.size AND d.runtime_ticks = i.runtime_ticks
		WHERE i.type IN ('Video', 'Episode') AND i.is_folder = 0 AND i.extra_type IS NULL
		ORDER BY i.size DESC, i.runtime_ticks, i.path`)
	if err != nil {
		return issue, err
	}
	defer rows.Close()
	var current *HealthSample
	var key string
	for rows.Next() {
		var id, name, path string
		var size, ticks int64
		if err := rows.Scan(&id, &name, &path, &size, &ticks); err != nil {
			return issue, err
		}
		if k := fmt.Sprintf("%d|%d", size, ticks); k != key {
			key = k
			issue.Count++
			current = nil
			if len(issue.Samples) < healthSamples {
				issue.Samples = append(issue.Samples, HealthSample{
					ID: id, Name: fmt.Sprintf("%s — %.1f GB each", name, float64(size)/1e9), Path: path,
				})
				current = &issue.Samples[len(issue.Samples)-1]
			}
		}
		if current != nil {
			// The folder and file, which is what tells two copies apart.
			label := filepath.Join(filepath.Base(filepath.Dir(path)), filepath.Base(path))
			current.Parts = append(current.Parts, HealthPart{ID: id, Name: label})
		}
	}
	return issue, rows.Err()
}

// tagLibraries names each sample's library — the view the app knows it by —
// so the app can keep a private library's titles out of the report outside
// the private room, and the rest out of it inside. One query for every kind.
func (s *Store) tagLibraries(issues []HealthIssue) {
	var ids []any
	for _, issue := range issues {
		for _, sample := range issue.Samples {
			ids = append(ids, sample.ID)
		}
	}
	if len(ids) == 0 {
		return
	}
	rows, err := s.DB.Query(`
		SELECT i.id, COALESCE(
			(SELECT f.view_id FROM library_folder f WHERE f.folder_id =
				COALESCE(i.library_id, (SELECT s.library_id FROM item s WHERE s.id = i.series_id))),
			COALESCE(i.library_id, ''))
		FROM item i WHERE i.id IN (?`+strings.Repeat(",?", len(ids)-1)+`)`, ids...)
	if err != nil {
		return
	}
	defer rows.Close()
	library := map[string]string{}
	for rows.Next() {
		var id, lib string
		if rows.Scan(&id, &lib) == nil {
			library[id] = lib
		}
	}
	for i := range issues {
		for j := range issues[i].Samples {
			issues[i].Samples[j].Library = library[issues[i].Samples[j].ID]
		}
	}
}
