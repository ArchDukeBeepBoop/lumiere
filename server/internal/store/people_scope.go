package store

import "strings"

// PeopleScope limits a people list to the titles of some libraries. The app
// sends the private room's libraries as Only while the room is open, and as
// Exclude outside it, so a person credited only on private titles is never
// offered outside the room and the room never offers anyone from the rest of
// the library. The zero value is the whole library.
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

// clause is SQL over a credit's item, aliased i, and its arguments. Episodes
// and seasons carry their library like their show, so i.library_id is enough.
func (sc PeopleScope) clause() (string, []any) {
	var parts []string
	var args []any
	list := func(ids []string) string {
		for _, id := range ids {
			args = append(args, id)
		}
		return strings.TrimSuffix(strings.Repeat("?,", len(ids)), ",")
	}
	if len(sc.Only) > 0 {
		parts = append(parts, "i.library_id IN ("+list(sc.Only)+")")
	}
	if len(sc.Exclude) > 0 {
		parts = append(parts, "COALESCE(i.library_id, '') NOT IN ("+list(sc.Exclude)+")")
	}
	if len(parts) == 0 {
		return "1", nil
	}
	return strings.Join(parts, " AND "), args
}
