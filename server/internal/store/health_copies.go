package store

import (
	"fmt"
	"path/filepath"
)

// duplicateCopies finds videos that are the same file twice: the same size to
// the byte and the same running time. Films are left to duplicateFilms, which
// matches them by title; this is for everything named after its file — home
// video, clips, episodes — where two copies have different names. 11 copies,
// 7 GB, in the private libraries alone on 2026-12-14. Nothing is removed here:
// the app offers Move to Trash on each copy.
//
// Compared within one room: a private file's name is not given beside another's, outside or in.
func (s *Store) duplicateCopies() (HealthIssue, error) {
	issue := HealthIssue{Kind: "DuplicateCopies", Samples: []HealthSample{}}
	rooms, err := s.LibraryRooms()
	if err != nil {
		return issue, err
	}
	rows, err := s.DB.Query(`
		SELECT i.id, i.name, COALESCE(i.path, ''), i.size, i.runtime_ticks,
		       COALESCE(i.library_id, (SELECT s.library_id FROM item s WHERE s.id = i.series_id), '')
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
	copies := map[string]*HealthSample{}
	var order []string
	for rows.Next() {
		var id, name, path, folder string
		var size, ticks int64
		if err := rows.Scan(&id, &name, &path, &size, &ticks, &folder); err != nil {
			return issue, err
		}
		key := fmt.Sprintf("%d|%d|%t", size, ticks, rooms.In(folder, true))
		if copies[key] == nil {
			copies[key] = &HealthSample{ID: id, Name: fmt.Sprintf("%s — %.1f GB each", name, float64(size)/1e9), Path: path}
			order = append(order, key)
		}
		// The folder and file, which is what tells two copies apart.
		label := filepath.Join(filepath.Base(filepath.Dir(path)), filepath.Base(path))
		copies[key].Parts = append(copies[key].Parts, HealthPart{ID: id, Name: label})
	}
	if err := rows.Err(); err != nil {
		return issue, err
	}
	var ids []string
	for _, key := range order {
		for _, part := range copies[key].Parts {
			ids = append(ids, part.ID)
		}
	}
	details, err := s.copyDetails(ids)
	if err != nil {
		return issue, err
	}
	for _, key := range order {
		if len(copies[key].Parts) < 2 {
			continue
		}
		for i := range copies[key].Parts {
			part := &copies[key].Parts[i]
			if c, known := details[part.ID]; known {
				part.File = &c.CopyDetails
			}
		}
		issue.Samples = append(issue.Samples, *copies[key])
	}
	return issue, nil
}
