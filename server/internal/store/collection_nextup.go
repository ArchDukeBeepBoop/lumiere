package store

// SeriesNext is, for each film series under way, the next film to watch.
//
// A collection is "under way" once any of its films is watched. The next one
// is the first unwatched film after the latest watched one, in release order —
// so finishing Alien offers Aliens, and watching Aliens out of turn does not
// send you back to Alien. A collection with nothing watched after the last
// watched film offers nothing: it is finished, or you stopped on purpose.
// Films only; a show in a collection has its own Next Up.
func (s *Store) SeriesNext(limit int) ([]string, error) {
	rows, err := s.DB.Query(`
		SELECT l.parent_id, m.id, COALESCE(u.played, 0), COALESCE(u.last_played, '')
		FROM link l
		JOIN item b ON b.id = l.parent_id AND b.type = 'BoxSet'
		JOIN item m ON m.id = l.child_id AND m.type = 'Movie' AND m.extra_type IS NULL
		LEFT JOIN user_data u ON u.item_id = m.id
		ORDER BY l.parent_id, COALESCE(m.premiere_date, printf('%04d', m.production_year), '9999'), m.sort_name`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	type film struct {
		id     string
		played bool
		last   string
	}
	collections := map[string][]film{}
	var order []string
	for rows.Next() {
		var c, id, last string
		var played int
		if rows.Scan(&c, &id, &played, &last) != nil {
			continue
		}
		if _, ok := collections[c]; !ok {
			order = append(order, c)
		}
		collections[c] = append(collections[c], film{id, played == 1, last})
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	type pick struct{ id, when string }
	var picks []pick
	seen := map[string]bool{}
	for _, c := range order {
		films := collections[c]
		lastWatched, when := -1, ""
		for i, f := range films {
			if f.played {
				lastWatched = i
				if f.last > when {
					when = f.last
				}
			}
		}
		if lastWatched < 0 {
			continue
		}
		for _, f := range films[lastWatched+1:] {
			if !f.played {
				if !seen[f.id] {
					seen[f.id] = true
					picks = append(picks, pick{f.id, when})
				}
				break
			}
		}
	}
	// Most recently continued first, as Next Up orders shows.
	for i := 1; i < len(picks); i++ {
		for j := i; j > 0 && picks[j].when > picks[j-1].when; j-- {
			picks[j], picks[j-1] = picks[j-1], picks[j]
		}
	}
	var ids []string
	for _, p := range picks {
		if len(ids) == limit {
			break
		}
		ids = append(ids, p.id)
	}
	return ids, rows.Err()
}

// NextInCollection is the title after this one, and the collection's name:
// in an anime franchise, the next entry in the order it came out (the
// collection's own order, which the AniList pass keeps); in any other
// collection, the next film or show by release date. A franchise is asked
// first — Monogatari's next arc over a "Vampires" theme that also holds it.
//
// Within the title's own room: neither a private collection's name nor a private title is
// given for one outside it.
func (s *Store) NextInCollection(itemID string) (nextID, collection, collectionID string, err error) {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return "", "", "", err
	}
	private := rooms.In(s.ItemLibrary(itemID), true)
	where, args := rooms.Clause("b.library_id", private)
	rows, err := s.DB.Query(`
		SELECT b.id, b.name, EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = b.id AND v.kind = 'anilist:franchise')
		FROM link l JOIN item b ON b.id = l.parent_id AND b.type = 'BoxSet'
		WHERE l.child_id = ? AND `+where+` ORDER BY 3 DESC, b.name`, append([]any{itemID}, args...)...)
	if err != nil {
		return "", "", "", err
	}
	defer rows.Close()
	type box struct {
		id, name  string
		franchise bool
	}
	var boxes []box
	for rows.Next() {
		var b box
		if err := rows.Scan(&b.id, &b.name, &b.franchise); err != nil {
			return "", "", "", err
		}
		boxes = append(boxes, b)
	}
	if err := rows.Err(); err != nil {
		return "", "", "", err
	}
	rows.Close()
	where, args = rooms.Clause("m.library_id", private)
	for _, b := range boxes {
		order := `COALESCE(m.premiere_date, printf('%04d', m.production_year), '9999'), m.sort_name`
		if b.franchise {
			order = `l.position, ` + order
		}
		ids, err := s.ids(`
			SELECT m.id FROM link l JOIN item m ON m.id = l.child_id AND m.type IN ('Movie', 'Series')
			WHERE l.parent_id = ? AND `+where+` ORDER BY `+order, append([]any{b.id}, args...)...)
		if err != nil {
			return "", "", "", err
		}
		for i, id := range ids {
			if id == itemID && i+1 < len(ids) {
				return ids[i+1], b.name, b.id, nil
			}
		}
	}
	return "", "", "", nil
}
