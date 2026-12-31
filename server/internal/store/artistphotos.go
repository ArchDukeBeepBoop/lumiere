package store

import "time"

// ArtistPhotoAgain is how long a name nobody had a photo for is left before
// asking again.
const ArtistPhotoAgain = 60 * 24 * time.Hour

// Artist is one, by id and name.
type Artist struct{ ID, Name string }

// ArtistsNeedingPhotos lists up to `limit` artists with no picture who are
// credited in a library that may be looked up (OpenFolders), and were not asked
// about lately. One whose picture was taken off by hand stays without.
func (s *Store) ArtistsNeedingPhotos(limit int, now time.Time) ([]Artist, error) {
	folders, err := s.OpenFolders()
	if err != nil || len(folders) == 0 {
		return nil, err
	}
	names, err := s.creditedArtists(folders)
	if err != nil {
		return nil, err
	}
	credited := map[string]bool{}
	for _, n := range names {
		credited[n] = true
	}
	rows, err := s.DB.Query(`SELECT a.id, a.name FROM item a WHERE a.type = 'MusicArtist' AND COALESCE(a.name, '') <> ''
		AND NOT EXISTS (SELECT 1 FROM image g WHERE g.item_id = a.id AND g.kind = 'Primary')
		AND NOT EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = a.id AND v.kind = 'art:removed' AND v.value = 'Primary')
		AND NOT EXISTS (SELECT 1 FROM artist_photo p WHERE p.item_id = a.id AND p.asked_at > ?)
		ORDER BY a.name, a.id`, now.Add(-ArtistPhotoAgain).UTC().Format(time.RFC3339))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []Artist
	for rows.Next() && len(out) < limit {
		var a Artist
		if err := rows.Scan(&a.ID, &a.Name); err != nil {
			return nil, err
		}
		if credited[sqliteLower(a.Name)] {
			out = append(out, a)
		}
	}
	return out, rows.Err()
}

// AskedForPhoto notes that an artist was looked up; file is "" for none.
func (s *Store) AskedForPhoto(id, file string, now time.Time) error {
	_, err := s.DB.Exec(`INSERT INTO artist_photo (item_id, file, asked_at) VALUES (?, ?, ?)
		ON CONFLICT(item_id) DO UPDATE SET file = excluded.file, asked_at = excluded.asked_at`,
		id, file, now.UTC().Format(time.RFC3339))
	return err
}

// PhotoFile is the file an artist's photo was found under; "" for none.
func (s *Store) PhotoFile(id string) (file string) {
	s.DB.QueryRow(`SELECT file FROM artist_photo WHERE item_id = ?`, id).Scan(&file)
	return file
}

// SetFoundPhoto gives an artist a picture found for them, unless one was chosen
// by hand in the meantime. Says whether it did.
func (s *Store) SetFoundPhoto(id, path, tag string) (bool, error) {
	r, err := s.DB.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?, 'Primary', 0, ?, ?)
		ON CONFLICT DO NOTHING`, id, path, tag)
	if err != nil {
		return false, err
	}
	n, _ := r.RowsAffected()
	return n > 0, nil
}
