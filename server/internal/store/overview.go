package store

// Overview is the library described in a few numbers.
type Overview struct {
	Films, Shows, Episodes, Videos, Albums, Tracks int
	Bytes                                          int64
	WatchedFilms, WatchedEpisodes                  int
	AddedThisMonth                                 int
	Largest                                        []OverviewFile
}

// OverviewFile is one of the largest files.
type OverviewFile struct {
	Name  string
	Bytes int64
}

// LibraryOverview counts what one room holds and how much of it is
// watched. Informative, not a dashboard: a handful of numbers read once.
func (s *Store) LibraryOverview(private bool) (Overview, error) {
	var o Overview
	rooms, err := s.LibraryRooms()
	if err != nil {
		return o, err
	}
	room, args := rooms.Clause("i.library_id", private)
	count := func(what string) string { return "COALESCE(SUM(" + what + "), 0), " }
	err = s.DB.QueryRow(`SELECT `+
		count(`i.type = 'Movie' AND i.extra_type IS NULL`)+
		count(`i.type = 'Series'`)+
		count(`i.type = 'Episode' AND i.extra_type IS NULL`)+
		count(`i.type = 'Video' AND i.extra_type IS NULL`)+
		count(`i.type = 'MusicAlbum'`)+
		count(`i.type = 'Audio'`)+
		`COALESCE(SUM(CASE WHEN i.is_folder = 0 THEN i.size END), 0), `+
		`COALESCE(SUM(i.is_folder = 0 AND i.extra_type IS NULL
		              AND i.date_created >= strftime('%Y-%m-01', 'now')), 0)
		FROM item i WHERE `+room, args...).Scan(
		&o.Films, &o.Shows, &o.Episodes, &o.Videos, &o.Albums, &o.Tracks, &o.Bytes, &o.AddedThisMonth)
	if err != nil {
		return o, err
	}
	err = s.DB.QueryRow(`SELECT COALESCE(SUM(i.type = 'Movie'), 0), COALESCE(SUM(i.type = 'Episode'), 0)
		FROM user_data u JOIN item i ON i.id = u.item_id WHERE u.played = 1 AND `+room, args...).Scan(
		&o.WatchedFilms, &o.WatchedEpisodes)
	if err != nil {
		return o, err
	}
	rows, err := s.DB.Query(`
		SELECT CASE WHEN i.type = 'Episode' AND COALESCE(i.series_name, '') <> ''
		            THEN i.series_name || ' — ' || i.name ELSE i.name END, i.size
		FROM item i WHERE i.is_folder = 0 AND i.size IS NOT NULL AND `+room+` ORDER BY i.size DESC LIMIT 5`, args...)
	if err != nil {
		return o, err
	}
	defer rows.Close()
	for rows.Next() {
		var f OverviewFile
		if err := rows.Scan(&f.Name, &f.Bytes); err != nil {
			return o, err
		}
		o.Largest = append(o.Largest, f)
	}
	return o, rows.Err()
}
