package store

import (
	"errors"
	"os"
	"sort"
	"strings"
)

// removedRow is one row taken out of the library, as it was.
type removedRow struct {
	id, at, row string
	fields      map[string]any
}

func (r removedRow) text(field string) string {
	v, _ := r.fields[field].(string)
	return v
}

// above is the removed row this one sits under, if there is one.
func (r removedRow) above(removed map[string]removedRow) (removedRow, bool) {
	for _, field := range []string{"parent_id", "season_id", "series_id"} {
		if up, ok := removed[r.text(field)]; ok && up.id != r.id {
			return up, true
		}
	}
	return removedRow{}, false
}

func (s *Store) removedRows(where string, args ...any) ([]removedRow, error) {
	rows, err := s.DB.Query(`SELECT id, removed_at, row FROM removed_item `+where, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []removedRow
	for rows.Next() {
		var r removedRow
		if err := rows.Scan(&r.id, &r.at, &r.row); err != nil {
			return nil, err
		}
		var err error
		if r.fields, err = readRow(r.row); err != nil {
			return nil, err
		}
		out = append(out, r)
	}
	return out, rows.Err()
}

// removedWith is a removed row and what went with it: beneath it, and in the same act. By the
// time alone, restoring one of several titles removed in one second restored them all.
func (s *Store) removedWith(id string) ([]removedRow, error) {
	all, err := s.removedRows(`WHERE removed_at = (SELECT removed_at FROM removed_item WHERE id = ?)`, id)
	if err != nil {
		return nil, err
	}
	in := map[string]bool{id: true}
	var out []removedRow
	for grew := true; grew; {
		grew = false
		out = out[:0]
		for _, r := range all {
			if !in[r.id] && (in[r.text("parent_id")] || in[r.text("season_id")] || in[r.text("series_id")]) {
				in[r.id], grew = true, true
			}
			if in[r.id] {
				out = append(out, r)
			}
		}
	}
	return out, nil
}

// ErrDriveAway: the folder a title's files are in cannot be reached. Its files are then not
// known to be gone, only out of reach.
var ErrDriveAway = errors.New("the drive with these files is not connected")

// PathsUnder lists an item, in the library or taken out of it, with everything under it, and
// what to move to the Trash for them: a folder as one thing, and not its files again. A folder
// that also holds another title's files stays, and only this title's own files go.
func (s *Store) PathsUnder(id string) (ids, paths []string, err error) {
	files, folders := []string{}, []string{}
	add := func(path string, folder bool) {
		if path = strings.TrimRight(path, "/"); path == "" {
			return
		}
		if folder {
			folders = append(folders, path)
		} else {
			files = append(files, path)
		}
	}
	known, err := s.ids(`SELECT id FROM item WHERE id = ? AND type <> 'CollectionFolder'`, id)
	if err != nil {
		return nil, nil, err
	}
	if len(known) > 0 {
		if ids, err = s.Descendants(id); err != nil {
			return nil, nil, err
		}
		for _, itemID := range ids {
			var path string
			var folder bool
			if err := s.DB.QueryRow(`SELECT COALESCE(path, ''), is_folder FROM item WHERE id = ?`, itemID).Scan(&path, &folder); err != nil {
				return nil, nil, err
			}
			add(path, folder)
		}
	} else {
		removed, err := s.removedWith(id)
		if err != nil {
			return nil, nil, err
		}
		for _, r := range removed {
			ids = append(ids, r.id)
			folder, _ := r.fields["is_folder"].(int64)
			add(r.text("path"), folder != 0)
		}
	}
	others, err := s.pathsBeside(ids)
	if err != nil {
		return nil, nil, err
	}
	sort.Slice(folders, func(i, j int) bool { return len(folders[i]) < len(folders[j]) })
	taken := func(path string) bool {
		for _, p := range paths {
			if path == p || strings.HasPrefix(path, p+"/") {
				return true
			}
		}
		return false
	}
	for _, folder := range folders {
		at := sort.SearchStrings(others, folder)
		shared := at < len(others) && others[at] == folder
		at = sort.SearchStrings(others, folder+"/")
		shared = shared || at < len(others) && strings.HasPrefix(others[at], folder+"/")
		if !shared && !taken(folder) {
			paths = append(paths, folder)
		}
	}
	for _, file := range files {
		if !taken(file) {
			paths = append(paths, file)
		}
	}
	return ids, paths, s.reachable(paths)
}

// pathsBeside is every path the library knows that is not one of these items', sorted:
// other titles, those taken out of the library with their files kept, and library folders.
func (s *Store) pathsBeside(ids []string) ([]string, error) {
	mine := map[string]bool{}
	for _, id := range ids {
		mine[id] = true
	}
	rows, err := s.DB.Query(`SELECT id, path FROM item WHERE COALESCE(path, '') <> ''
		UNION ALL SELECT id, json_extract(row, '$.path') FROM removed_item WHERE COALESCE(json_extract(row, '$.path'), '') <> ''`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var id, path string
		if err := rows.Scan(&id, &path); err != nil {
			return nil, err
		}
		if !mine[id] {
			out = append(out, strings.TrimRight(path, "/"))
		}
	}
	sort.Strings(out)
	return out, rows.Err()
}

// reachable fails when a path is missing and so is the library folder it was in.
func (s *Store) reachable(paths []string) error {
	roots, err := s.ids(`SELECT path FROM item WHERE type = 'CollectionFolder' AND COALESCE(path, '') <> ''`)
	if err != nil {
		return err
	}
	for _, path := range paths {
		if _, err := os.Stat(path); err == nil {
			continue
		}
		for _, root := range roots {
			if root = strings.TrimRight(root, "/"); strings.HasPrefix(path, root+"/") {
				if _, err := os.Stat(root); err != nil {
					return ErrDriveAway
				}
			}
		}
	}
	return nil
}
