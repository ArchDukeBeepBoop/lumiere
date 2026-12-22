package store

import (
	"path/filepath"
	"strings"
)

// PrivateRoots are the folders on disk behind the libraries the app marks
// private, for keeping them out of the log. See `logsafe`.
// PrivateLibraryNames is what the private libraries are called: each folder's
// name and last path part, and the library's own name, for the log to hide —
// "scanned library=<name>" named a private library after every scan.
func (s *Store) PrivateLibraryNames() []string {
	var names []string
	seen := map[string]bool{}
	add := func(n string) {
		if n = strings.TrimSpace(n); len(n) >= 2 && !seen[n] {
			seen[n] = true
			names = append(names, n)
		}
	}
	for _, p := range s.PrivateRoots() {
		add(filepath.Base(strings.TrimRight(p, "/")))
	}
	views := s.privateViews()
	if len(views) == 0 {
		return names
	}
	in := "?" + strings.Repeat(",?", len(views)-1)
	rows, err := s.DB.Query(`SELECT name FROM item WHERE name IS NOT NULL AND (id IN (`+in+`) OR id IN
		(SELECT folder_id FROM library_folder WHERE view_id IN (`+in+`)))`, append(views, views...)...)
	if err != nil {
		return names
	}
	defer rows.Close()
	for rows.Next() {
		var n string
		if rows.Scan(&n) == nil {
			add(n)
		}
	}
	return names
}

func (s *Store) privateViews() []any {
	raw, _ := s.Meta("private_libraries")
	var views []any
	for _, v := range strings.Split(raw, ",") {
		if v = strings.TrimSpace(v); v != "" {
			views = append(views, v)
		}
	}
	return views
}

func (s *Store) PrivateRoots() []string {
	views := s.privateViews()
	if len(views) == 0 {
		return nil
	}
	rows, err := s.DB.Query(`SELECT path FROM item WHERE path IS NOT NULL AND id IN
		(SELECT folder_id FROM library_folder WHERE view_id IN (?`+strings.Repeat(",?", len(views)-1)+`))`, views...)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var p string
		if rows.Scan(&p) == nil && p != "" {
			out = append(out, p)
		}
	}
	return out
}
