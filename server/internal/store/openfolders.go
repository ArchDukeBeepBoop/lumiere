package store

import "strings"

// OpenFolders are the library folders whose titles and names may be sent to a
// provider: neither private nor in a library kept off lookups. An error means
// unknown, and then nothing may be.
func (s *Store) OpenFolders() ([]string, error) {
	shut := map[string]bool{}
	for _, key := range []string{MetaPrivateLibraries, MetaLookupSkipped} {
		raw, err := s.Meta(key)
		if err != nil {
			return nil, err
		}
		for _, id := range strings.Split(raw, ",") {
			shut[strings.TrimSpace(id)] = true
		}
	}
	rows, err := s.DB.Query(`SELECT folder_id, view_id FROM library_folder`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	seen, closed := []string{}, map[string]bool{}
	for rows.Next() {
		var folder, view string
		if err := rows.Scan(&folder, &view); err != nil {
			return nil, err
		}
		seen = append(seen, folder)
		// A folder in two libraries is shut if either is.
		closed[folder] = closed[folder] || shut[folder] || shut[view]
	}
	var out []string
	for _, folder := range seen {
		if !closed[folder] {
			closed[folder] = true // once
			out = append(out, folder)
		}
	}
	return out, rows.Err()
}
