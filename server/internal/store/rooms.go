package store

import (
	"sort"
	"strings"
)

// MetaPrivateLibraries lists the libraries the apps keep in the private room.
const MetaPrivateLibraries = "private_libraries"

// LibraryRooms describes each library folder: whether it is private, and
// whether automatic collections leave it out (3D and My Videos — clips, not
// films in series).
type LibraryRooms struct {
	Private  map[string]bool // folder id → private
	Excluded map[string]bool // folder id → never collected automatically
	View     map[string]string
	// HasPrivate is whether anything is private at all.
	HasPrivate bool
}

var autoExcludedNames = map[string]bool{"3d": true, "my videos": true}

// LibraryRooms reads which folders are private. An error means it is not known, and
// then a caller shows, builds and sends nothing: read as "none are", one failed query
// put private titles in the main room's collections and on the desktop widget.
func (s *Store) LibraryRooms() (LibraryRooms, error) {
	out := LibraryRooms{Private: map[string]bool{}, Excluded: map[string]bool{}, View: map[string]string{}}
	raw, err := s.Meta(MetaPrivateLibraries)
	if err != nil {
		return out, err
	}
	private := map[string]bool{}
	for _, v := range strings.Split(raw, ",") {
		if v = strings.TrimSpace(v); v != "" {
			private[v] = true
		}
	}
	out.HasPrivate = len(private) > 0
	rows, err := s.DB.Query(`SELECT lf.folder_id, lf.view_id, COALESCE(v.name, '') FROM library_folder lf
		LEFT JOIN item v ON v.id = lf.view_id`)
	if err != nil {
		return out, err
	}
	defer rows.Close()
	for rows.Next() {
		var folder, view, name string
		if err := rows.Scan(&folder, &view, &name); err != nil {
			return out, err
		}
		out.View[folder] = view
		// A folder in two libraries is private if either is.
		out.Private[folder] = out.Private[folder] || private[view] || private[folder]
		out.Excluded[folder] = out.Excluded[folder] || autoExcludedNames[strings.ToLower(strings.TrimSpace(name))]
	}
	return out, rows.Err()
}

// Room is the room a folder belongs to, and whether that is known. What is in no folder (a
// collection, a playlist) is the main room's. A folder no library owns any more is the
// private room's, where there is one: nothing says it may be named outside. A pass that
// builds something leaves out what is not known.
func (r LibraryRooms) Room(folder string) (private, known bool) {
	if folder == "" {
		return false, true
	}
	if _, owned := r.View[folder]; !owned {
		return r.HasPrivate, !r.HasPrivate
	}
	return r.Private[folder], true
}

// In says whether what is in a folder is listed in a room.
func (r LibraryRooms) In(folder string, private bool) bool {
	is, _ := r.Room(folder)
	return is == private
}

// Clause is In for a query, on the column holding the folder.
func (r LibraryRooms) Clause(column string, private bool) (string, []any) {
	if !r.HasPrivate {
		if private {
			return "0", nil
		}
		return "1", nil
	}
	var open []any
	for folder := range r.View {
		if !r.Private[folder] {
			open = append(open, folder)
		}
	}
	main := "COALESCE(" + column + ", '') = ''"
	if len(open) > 0 {
		main = "(" + main + " OR " + column + " IN (?" + strings.Repeat(",?", len(open)-1) + "))"
	}
	if private {
		return "NOT " + main, open
	}
	return main, open
}

// PrivateFolders are the private libraries' folders, in a fixed order.
func (r LibraryRooms) PrivateFolders() []string {
	var out []string
	for folder, private := range r.Private {
		if private {
			out = append(out, folder)
		}
	}
	sort.Strings(out)
	return out
}

// LibrariesOf is the library folder each of these titles is in, "" for none. A title that is
// gone is left out.
func (s *Store) LibrariesOf(ids []string) (map[string]string, error) {
	out := map[string]string{}
	for len(ids) > 0 {
		batch := ids[:min(500, len(ids))]
		ids = ids[len(batch):]
		args := make([]any, len(batch))
		for i, id := range batch {
			args[i] = id
		}
		rows, err := s.DB.Query(`SELECT id, COALESCE(library_id, '') FROM item WHERE id IN (`+placeholders(len(batch))+`)`, args...)
		if err != nil {
			return nil, err
		}
		for rows.Next() {
			var id, folder string
			if err := rows.Scan(&id, &folder); err != nil {
				rows.Close()
				return nil, err
			}
			out[id] = folder
		}
		if err := rows.Err(); err != nil {
			return nil, err
		}
		rows.Close()
	}
	return out, nil
}

// PrivateViews are the private libraries themselves, in a fixed order.
func (r LibraryRooms) PrivateViews() []string {
	seen := map[string]bool{}
	var out []string
	for folder, private := range r.Private {
		if view := r.View[folder]; private && !seen[view] {
			seen[view] = true
			out = append(out, view)
		}
	}
	sort.Strings(out)
	return out
}

// IsPrivate says whether one title is in a private library. Not known counts as yes.
func (s *Store) IsPrivate(id string) bool {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return true
	}
	var folder string
	if s.DB.QueryRow(`SELECT COALESCE(library_id, '') FROM item WHERE id = ?`, id).Scan(&folder) != nil {
		return rooms.HasPrivate
	}
	return rooms.In(folder, true)
}
