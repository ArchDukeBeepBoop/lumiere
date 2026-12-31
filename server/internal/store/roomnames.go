package store

import (
	"path"
	"strings"
)

// The names each room holds, for the nightly look at whether the private room's have turned up
// anywhere outside it. See internal/leaks.

// PrivateNames are the names nothing in the main room has: titles and their files, and people
// credited on nothing else. None when nothing is private.
func (s *Store) PrivateNames() ([]string, error) {
	rooms, err := s.LibraryRooms()
	if err != nil || !rooms.HasPrivate {
		return nil, err
	}
	in, args := rooms.Clause("library_id", true)
	var out []string
	add := func(n string) { out = append(out, n) }
	// An episode's own title is left out: "Connection Lost" is one, and every log says so.
	err = s.eachName(`SELECT iif(type = 'Episode', '', name), iif(type = 'Episode', '', original_title), path
		FROM item WHERE type <> 'Season' AND `+in, args, add)
	if err != nil {
		return nil, err
	}
	in, args = rooms.Clause("i.library_id", true)
	err = s.eachName(`SELECT p.name, '', '' FROM person p JOIN item i ON i.id = p.item_id
		GROUP BY p.name HAVING MIN(`+in+`) = 1`, args, add)
	return out, err
}

// EachOpenName calls use with every name in the main room. A private library's own row, and
// a collection kept in the private room, are in no library and are not the main room's.
func (s *Store) EachOpenName(use func(string)) error {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return err
	}
	in, args := rooms.Clause("library_id", false)
	if views := rooms.PrivateViews(); len(views) > 0 {
		in += ` AND id NOT IN (` + placeholders(len(views)) + `)`
		for _, v := range views {
			args = append(args, v)
		}
	}
	err = s.eachName(`SELECT name, original_title, path FROM item WHERE `+in+`
		AND NOT EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = item.id AND v.kind = 'room:private')`, args, use)
	if err != nil {
		return err
	}
	in, args = rooms.Clause("i.library_id", false)
	return s.eachName(`SELECT DISTINCT p.name, '', '' FROM person p JOIN item i ON i.id = p.item_id WHERE `+in, args, use)
}

// eachName reads rows of a name, another name and a path, and gives use both names and the
// file's own, without its ending.
func (s *Store) eachName(query string, args []any, use func(string)) error {
	rows, err := s.DB.Query(query, args...)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var name, other, file *string
		if err := rows.Scan(&name, &other, &file); err != nil {
			return err
		}
		for _, n := range []*string{name, other} {
			if n != nil && *n != "" {
				use(*n)
			}
		}
		if file != nil && *file != "" {
			base := path.Base(*file)
			use(strings.TrimSuffix(base, path.Ext(base)))
		}
	}
	return rows.Err()
}
