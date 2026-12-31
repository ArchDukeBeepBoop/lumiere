package store

import "strings"

// PeopleScope limits a people list to one room. The app sends the private room's
// libraries as Only while the room is open, and as Exclude outside it, so a person
// credited only on private titles is never offered outside the room and the room never
// offers anyone from the rest of the library.
type PeopleScope struct {
	Only, Exclude []string
}

// ParsePeopleScope reads comma-separated library ids, ignoring blanks.
func ParsePeopleScope(only, exclude string) PeopleScope {
	split := func(s string) []string {
		var out []string
		for _, part := range strings.Split(s, ",") {
			if part = strings.TrimSpace(part); part != "" {
				out = append(out, NormalizeID(part))
			}
		}
		return out
	}
	return PeopleScope{Only: split(only), Exclude: split(exclude)}
}

// peopleClause is SQL over a credit's item, aliased i, and its arguments. The apps name
// libraries and an item names its folder: compared as they came the two never met, and the
// main room's search offered people credited only on private titles (2026-12-28). Outside
// the room the server's own list of what is private counts too, whatever was asked.
func (s *Store) peopleClause(sc PeopleScope) (string, []any, error) {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return "", nil, err
	}
	if len(sc.Only) > 0 {
		folders := rooms.foldersOf(sc.Only)
		if len(folders) == 0 {
			return "0", nil, nil
		}
		return "i.library_id IN (" + placeholders(len(folders)) + ")", folders, nil
	}
	where, args := rooms.Clause("i.library_id", false)
	if hidden := rooms.foldersOf(sc.Exclude); len(hidden) > 0 {
		where += " AND COALESCE(i.library_id, '') NOT IN (" + placeholders(len(hidden)) + ")"
		args = append(args, hidden...)
	}
	return where, args, nil
}

// foldersOf are these libraries' folders.
func (r LibraryRooms) foldersOf(libraries []string) []any {
	var out []any
	for folder, view := range r.View {
		for _, id := range libraries {
			if id == view || id == folder {
				out = append(out, folder)
				break
			}
		}
	}
	return out
}
