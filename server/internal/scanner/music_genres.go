package scanner

import "database/sql"

// Music genres, from each track's genre tag.
//
// The scan read title, artist, album and year from a track and left its
// genre behind, so the Genres tab of a 2,303-track library listed nothing.
// A track's genres are kept as the video genres are — item_value rows of
// kind "genre" — and its album takes the genres of its tracks, so both the
// tab and an album's page have them.

// genreRead marks a track whose tag has been read, genre or none, so a
// library of untagged files is not probed again on every pass.
const genreRead = "genre:read"

// writeGenres files a track's genres, and its album's.
func writeGenres(db *sql.DB, trackID, albumID string, genres []string) {
	for _, g := range genres {
		db.Exec(`INSERT OR IGNORE INTO item_value (item_id, kind, value) VALUES (?, 'genre', ?)`, trackID, g)
		if albumID != "" {
			db.Exec(`INSERT OR IGNORE INTO item_value (item_id, kind, value) VALUES (?, 'genre', ?)`, albumID, g)
		}
	}
	db.Exec(`INSERT OR IGNORE INTO item_value (item_id, kind, value) VALUES (?, ?, '1')`, trackID, genreRead)
}

// fillMusicGenres reads the genre tag of tracks filed before genres were
// read — once each; returns how many it read.
func (s *Scanner) fillMusicGenres(libraryID string) int {
	if s.FFprobe == "" {
		return 0
	}
	rows, err := s.Store.DB.Query(`SELECT id, path, COALESCE(parent_id, '') FROM item i
		WHERE library_id = ? AND type = 'Audio' AND path IS NOT NULL AND path <> ''
		  AND NOT EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = i.id AND v.kind = ?)`, libraryID, genreRead)
	if err != nil {
		return 0
	}
	type track struct{ id, path, album string }
	var todo []track
	for rows.Next() {
		var t track
		if rows.Scan(&t.id, &t.path, &t.album) == nil {
			todo = append(todo, t)
		}
	}
	rows.Close() // cut short, the rest is read at the next scan
	read := 0
	for _, t := range todo {
		if tags, err := s.musicTags(t.path); err == nil {
			writeGenres(s.Store.DB, t.id, t.album, tags.Genres)
			read++
		}
	}
	if read > 0 {
		s.Log.Info("music: genres read", "library", libraryID, "tracks", read)
	}
	return read
}

// removedTracks are the tracks of a library taken out by hand, by path.
func (s *Scanner) removedTracks(libraryID string) (map[string]bool, error) {
	rows, err := s.Store.DB.Query(`SELECT json_extract(row, '$.path') FROM removed_item
		WHERE json_extract(row, '$.library_id') = ? AND json_extract(row, '$.path') IS NOT NULL`, libraryID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	removed := map[string]bool{}
	for rows.Next() {
		var path string
		if err := rows.Scan(&path); err != nil {
			return nil, err
		}
		removed[path] = true
	}
	return removed, rows.Err()
}
