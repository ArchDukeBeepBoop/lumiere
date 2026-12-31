package store

import "slices"

// Ignored is a finding someone chose to leave alone: a title's, or with KindOff a whole kind.
type Ignored struct{ Kind, Key, Name, Library string }

// DismissHealth leaves findings alone from now on. The key is the finding's own id; a season
// alone is kind MissingEpisodesSeason with the season's. Undone by RestoreHealth.
func (s *Store) DismissHealth(kind string, keys ...string) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, key := range keys {
		if _, err := tx.Exec(`INSERT INTO health_dismissed (kind, key) VALUES (?, ?) ON CONFLICT DO NOTHING`, kind, key); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// RestoreHealth brings ignored findings back: those named, or with no kind every one.
func (s *Store) RestoreHealth(kind string, keys ...string) (int, error) {
	if kind == "" {
		result, err := s.DB.Exec(`DELETE FROM health_dismissed`)
		if err != nil {
			return 0, err
		}
		n, err := result.RowsAffected()
		return int(n), err
	}
	restored := 0
	for batch := range slices.Chunk(keys, 500) {
		args := []any{kind}
		for _, key := range batch {
			args = append(args, key)
		}
		result, err := s.DB.Exec(`DELETE FROM health_dismissed WHERE kind = ? AND key IN (`+placeholders(len(batch))+`)`, args...)
		if err != nil {
			return restored, err
		}
		n, err := result.RowsAffected()
		if err != nil {
			return restored, err
		}
		restored += int(n)
	}
	return restored, nil
}

// ignored is every ignored key, by kind: read once for a report.
func (s *Store) ignored() (map[string]map[string]bool, error) {
	out := map[string]map[string]bool{}
	return out, s.eachRow(`SELECT kind, key FROM health_dismissed`, func(scan func(...any) error) error {
		var kind, key string
		if err := scan(&kind, &key); err != nil {
			return err
		}
		if out[kind] == nil {
			out[kind] = map[string]bool{}
		}
		out[kind][key] = true
		return nil
	})
}

// IgnoredHealth lists what is ignored in one room, by name. A title that is gone has neither
// name nor room, and is left out; a kind left out whole is told in both.
func (s *Store) IgnoredHealth(room *bool) ([]Ignored, error) {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return nil, err
	}
	out := []Ignored{}
	err = s.eachRow(`
		SELECT d.kind, d.key, i.id IS NOT NULL, COALESCE(i.type, ''), COALESCE(i.name, ''),
		       COALESCE(NULLIF(i.series_name, ''), sh.name, ''), COALESCE(i.library_id, sh.library_id, '')
		FROM health_dismissed d LEFT JOIN item i ON i.id = d.key LEFT JOIN item sh ON sh.id = i.series_id
		ORDER BY d.kind, COALESCE(sh.name, i.name), i.index_number, i.name`, func(scan func(...any) error) error {
		var f Ignored
		var isThere bool
		var typ, show, folder string
		if err := scan(&f.Kind, &f.Key, &isThere, &typ, &f.Name, &show, &folder); err != nil {
			return err
		}
		private, _ := rooms.Room(folder)
		if f.Key != KindOff && (!isThere || room != nil && private != *room) {
			return nil
		}
		if show != "" && (typ == "Season" || typ == "Episode") {
			f.Name = show + " — " + f.Name
		}
		if f.Library = folder; rooms.View[folder] != "" {
			f.Library = rooms.View[folder]
		}
		out = append(out, f)
		return nil
	})
	return out, err
}
