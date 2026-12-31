package store

import (
	"path/filepath"
	"strings"
)

// PrivateLibraryNames is what the private libraries are called: each folder's
// name and last path part, and the library's own name, for the log to hide —
// "scanned library=<name>" named a private library after every scan.
func (s *Store) PrivateLibraryNames() ([]string, error) {
	var names []string
	seen := map[string]bool{}
	add := func(n string) {
		if n = strings.TrimSpace(n); len(n) >= 2 && !seen[n] {
			seen[n] = true
			names = append(names, n)
		}
	}
	roots, err := s.PrivateRoots()
	if err != nil {
		return nil, err
	}
	for _, p := range roots {
		add(filepath.Base(strings.TrimRight(p, "/")))
	}
	found, err := s.ofPrivateLibraries("name", "id IN (%s) OR id IN (SELECT folder_id FROM library_folder WHERE view_id IN (%s))", 2)
	for _, n := range found {
		add(n)
	}
	return names, err
}

// PrivateRoots are the folders on disk behind the libraries the app marks
// private, for keeping them out of the log. See `logsafe`.
func (s *Store) PrivateRoots() ([]string, error) {
	return s.ofPrivateLibraries("path", "id IN (SELECT folder_id FROM library_folder WHERE view_id IN (%s))", 1)
}

// ofPrivateLibraries reads one column of the rows a rule picks, `lists` being how many times
// the rule names the private libraries.
func (s *Store) ofPrivateLibraries(column, rule string, lists int) ([]string, error) {
	raw, err := s.Meta(MetaPrivateLibraries)
	if err != nil {
		return nil, err
	}
	var views []any
	for _, v := range strings.Split(raw, ",") {
		if v = strings.TrimSpace(v); v != "" {
			views = append(views, v)
		}
	}
	if len(views) == 0 {
		return nil, nil
	}
	in := "?" + strings.Repeat(",?", len(views)-1)
	var args []any
	for range lists {
		args = append(args, views...)
	}
	rows, err := s.DB.Query("SELECT "+column+" FROM item WHERE COALESCE("+column+", '') <> '' AND ("+
		strings.ReplaceAll(rule, "%s", in)+")", args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var v string
		if err := rows.Scan(&v); err != nil {
			return nil, err
		}
		out = append(out, v)
	}
	return out, rows.Err()
}
