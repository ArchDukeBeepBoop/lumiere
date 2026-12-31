package store

// The raw material for collection suggestions: which titles the movie
// database files under the same film series, which of this library's
// collections already stands for that series, and what those hold.

// TmdbGroup is one film series as this library holds it.
type TmdbGroup struct {
	TmdbID       string
	Members      []string // item ids of the titles here in that series
	FirstName    string   // a member's name, for a fallback label
	CollectionID string   // the room's collection for the series, if any. See InCollection.
	Linked       map[string]bool
}

// TmdbGroups reads every title with a movie-database collection id.
func (s *Store) TmdbGroups() ([]TmdbGroup, error) {
	rows, err := s.DB.Query(`
		SELECT v.value, i.id, i.name FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE v.kind = 'provider:TmdbCollection' AND v.value <> '' AND i.type IN ('Movie', 'Series')
		ORDER BY v.value, COALESCE(i.premiere_date, ''), i.sort_name`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var groups []TmdbGroup
	index := map[string]int{}
	for rows.Next() {
		var tmdb, id, name string
		if err := rows.Scan(&tmdb, &id, &name); err != nil {
			return nil, err
		}
		at, ok := index[tmdb]
		if !ok {
			groups = append(groups, TmdbGroup{TmdbID: tmdb, FirstName: name, Linked: map[string]bool{}})
			at = len(groups) - 1
			index[tmdb] = at
		}
		groups[at].Members = append(groups[at].Members, id)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return groups, nil
}

// InCollection fills in the room's own collection for the series, and what it holds already.
func (s *Store) InCollection(g *TmdbGroup, private bool, rooms LibraryRooms) (err error) {
	if g.CollectionID, err = s.SeriesCollectionFor(g.TmdbID, private, rooms); err != nil || g.CollectionID == "" {
		return err
	}
	members, err := s.linkedMembers(g.CollectionID)
	for _, m := range members {
		g.Linked[m] = true
	}
	return err
}

// TmdbIDsHeld is every film's number in the movie database. Shows are numbered separately, so
// a show's number is left out: read as a film's, that film was never said to be missing.
func (s *Store) TmdbIDsHeld() (map[string]bool, error) {
	numbers, err := s.ids(`SELECT DISTINCT v.value FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE v.kind = 'provider:Tmdb' AND i.type = 'Movie'`)
	held := map[string]bool{}
	for _, n := range numbers {
		held[n] = true
	}
	return held, err
}

// SeriesCollection is a collection that knows its film series.
type SeriesCollection struct{ ID, Name, TmdbID string }

func (s *Store) CollectionsWithSeries() []SeriesCollection {
	rows, err := s.DB.Query(`SELECT b.id, b.name, v.value FROM item b
		JOIN item_value v ON v.item_id = b.id AND v.kind = 'tmdb_collection'
		WHERE b.type = 'BoxSet' AND v.value <> ''`)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out []SeriesCollection
	for rows.Next() {
		var c SeriesCollection
		rows.Scan(&c.ID, &c.Name, &c.TmdbID)
		out = append(out, c)
	}
	return out
}

// FilmsWithTmdb is every film here with that movie-database number. Shows have numbers of
// their own there, so one can share a film's and be another thing altogether.
func (s *Store) FilmsWithTmdb(id string) ([]string, error) {
	return s.ids(`SELECT v.item_id FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE v.kind = 'provider:Tmdb' AND v.value = ? AND i.type = 'Movie'`, id)
}

// DropShowsNumberedLike takes out of a film series' collection the shows that were put in it
// for sharing one of its films' numbers. A show added by hand has another number, and stays.
func (s *Store) DropShowsNumberedLike(collection string, films []string) (int, error) {
	if len(films) == 0 {
		return 0, nil
	}
	args := []any{collection}
	for _, f := range films {
		args = append(args, f)
	}
	shows, err := s.ids(`SELECT l.child_id FROM link l JOIN item i ON i.id = l.child_id AND i.type = 'Series'
		JOIN item_value v ON v.item_id = i.id AND v.kind = 'provider:Tmdb'
		WHERE l.parent_id = ? AND v.value IN (`+placeholders(len(films))+`)`, args...)
	if err != nil || len(shows) == 0 {
		return 0, err
	}
	return len(shows), s.RemoveLinks(collection, shows)
}

// ids reads a query's one column of ids.
func (s *Store) ids(query string, args ...any) ([]string, error) {
	rows, err := s.DB.Query(query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		out = append(out, id)
	}
	return out, rows.Err()
}

// SeriesToLookUp are the film series the movie database may be asked about: those of a film,
// or a collection, in a library that is looked up.
func (s *Store) SeriesToLookUp() (map[string]bool, error) {
	rows, err := s.DB.Query(`SELECT DISTINCT v.value FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE v.value <> '' AND ` + LookupAllowed("i") + `
		  AND ((v.kind = 'tmdb_collection' AND i.type = 'BoxSet')
		       OR (v.kind = 'provider:TmdbCollection' AND i.type IN ('Movie', 'Series')))`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := map[string]bool{}
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		out[id] = true
	}
	return out, rows.Err()
}

// EmptyCollectionsWithoutSeries are collections with no members, no series id
// and no failed lookup yet.
func (s *Store) EmptyCollectionsWithoutSeries() []SeriesCollection {
	rows, err := s.DB.Query(`SELECT b.id, b.name FROM item b WHERE b.type = 'BoxSet' AND ` + LookupAllowed("b") + `
		AND NOT EXISTS (SELECT 1 FROM link WHERE parent_id = b.id)
		AND NOT EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = b.id
		                AND v.kind IN ('tmdb_collection', 'tmdb_collection:searched'))`)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out []SeriesCollection
	for rows.Next() {
		var c SeriesCollection
		rows.Scan(&c.ID, &c.Name)
		out = append(out, c)
	}
	return out
}
