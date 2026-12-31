package store

// Collections made by the server, room by room. See api.AutoCollections.

// FilmNeedingSeries is a film with a movie-database id whose film series was
// never asked for.
type FilmNeedingSeries struct{ ID, Tmdb string }

// FilmsNeedingSeries lists up to `limit` of them. Only the Jellyfin import
// ever recorded a film's series; films named since joined none.
func (s *Store) FilmsNeedingSeries(limit int) []FilmNeedingSeries {
	rows, err := s.DB.Query(`
		SELECT i.id, v.value FROM item i
		JOIN item_value v ON v.item_id = i.id AND v.kind = 'provider:Tmdb' AND v.value <> ''
		WHERE i.type = 'Movie' AND `+LookupAllowed("i")+`
		  AND NOT EXISTS (SELECT 1 FROM item_value c WHERE c.item_id = i.id
		                  AND c.kind IN ('provider:TmdbCollection', 'tmdb_series:checked'))
		LIMIT ?`, limit)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out []FilmNeedingSeries
	for rows.Next() {
		var f FilmNeedingSeries
		rows.Scan(&f.ID, &f.Tmdb)
		out = append(out, f)
	}
	return out
}

// unknownFolder is no library's: LibraryRooms.Room says it is not known.
const unknownFolder = "?"

// ItemLibrary is the library folder an item is in, "" for none.
func (s *Store) ItemLibrary(id string) string {
	var lib string
	if s.DB.QueryRow(`SELECT COALESCE(library_id, '') FROM item WHERE id = ?`, id).Scan(&lib) != nil {
		return unknownFolder
	}
	return lib
}

// ItemName is what an item is called, "" where it cannot be read.
func (s *Store) ItemName(id string) string {
	var name string
	s.DB.QueryRow(`SELECT name FROM item WHERE id = ?`, id).Scan(&name)
	return name
}

// CreateCollectionIn makes a collection inside a library rather than under
// Collections — how a private library's collections stay in its room.
func (s *Store) CreateCollectionIn(name, library string, members []string) (string, error) {
	return s.CreateIn("BoxSet", name, library, members)
}

// SeriesCollectionFor is the collection already made for a film series in
// a room, if any. An error is not "none": a second would be made beside it.
func (s *Store) SeriesCollectionFor(tmdb string, private bool, rooms LibraryRooms) (string, error) {
	where, args := rooms.Clause("b.library_id", private)
	return s.first(`SELECT b.id FROM item b
		JOIN item_value v ON v.item_id = b.id AND v.kind = 'tmdb_collection' AND v.value = ?
		WHERE b.type = 'BoxSet' AND `+where+` ORDER BY b.id LIMIT 1`, append([]any{tmdb}, args...)...)
}

// CollectionHolding is the room's collection already holding most of these films,
// if any — a collection made by hand or by Jellyfin with no series id, which
// an automatic pass must adopt rather than duplicate. Most, not one: a list of
// favourites with one Alien film in it is not the Alien collection. Never a theme
// collection: holding every Alien film does not make Thinking Machines one either.
func (s *Store) CollectionHolding(members []string, private bool, rooms LibraryRooms) (string, error) {
	if len(members) == 0 {
		return "", nil
	}
	args := make([]any, len(members))
	for i, m := range members {
		args[i] = m
	}
	where, room := rooms.Clause("b.library_id", private)
	args = append(append(args, room...), len(members))
	return s.first(`SELECT l.parent_id FROM link l JOIN item b ON b.id = l.parent_id AND b.type = 'BoxSet'
		WHERE l.child_id IN (`+placeholders(len(members))+`) AND `+where+`
		  AND NOT EXISTS (SELECT 1 FROM item_value t WHERE t.item_id = l.parent_id AND t.kind = 'theme')
		GROUP BY l.parent_id HAVING count(*) * 2 > ? ORDER BY count(*) DESC, l.parent_id LIMIT 1`, args...)
}

// first is the first id a query finds, "" for none.
func (s *Store) first(query string, args ...any) (string, error) {
	ids, err := s.ids(query, args...)
	if err != nil || len(ids) == 0 {
		return "", err
	}
	return ids[0], nil
}
