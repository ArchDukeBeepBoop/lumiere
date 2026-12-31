package scanner

import (
	"database/sql"
	"fmt"
	"os"
	"path/filepath"
	"strings"

	"lumiere-server/internal/safefs"
)

// ensureSeries finds or creates the show a scanned episode belongs to.
//
// By the show's folder first, then by name. The path is the reliable half: it is
// the same string on both sides or it is a different show. Name matching alone
// split twenty-five shows in two on the first run — the folder says `Dr Stone`
// and the scraped title says `Dr. STONE`, so the scanner made a second series
// beside the real one, with no artwork, and filed the new episodes into it.
//
// Name is still tried, because a library reorganised after Jellyfin indexed it
// has the right show under a moved folder, and joining by name is better than a
// duplicate.
func ensureSeries(tx *sql.Tx, libraryID string, layout Layout) (string, error) {
	var id string
	if layout.SeriesPath != "" {
		err := tx.QueryRow(
			`SELECT id FROM item WHERE type = 'Series' AND path = ?`, layout.SeriesPath,
		).Scan(&id)
		if err == nil {
			return id, nil
		}
		if err != sql.ErrNoRows {
			return "", err
		}
		// A folder folded into another show (store.MergeSplitShows) files there.
		if tx.QueryRow(`SELECT item_id FROM item_value WHERE kind = 'folder:alias' AND value = ?`,
			layout.SeriesPath).Scan(&id) == nil {
			return id, nil
		}
	}

	// By name only where the years agree: "Rurouni Kenshin (2023)" is the
	// remake, not more of the 1996 show, though both strip to one name.
	var path string
	err := tx.QueryRow(
		`SELECT id, COALESCE(path, '') FROM item WHERE library_id = ? AND type = 'Series' AND name = ?
		   AND (? = 0 OR production_year IS NULL OR production_year = ?)`,
		libraryID, layout.Series, layout.Year, layout.Year,
	).Scan(&id, &path)
	apart := err == nil && yearApart(path, layout.SeriesPath)
	if err == nil && !apart {
		return id, nil
	}
	if err != nil && err != sql.ErrNoRows {
		return "", err
	}

	id = ItemID("series:" + libraryID + ":" + layout.Series)
	if apart {
		id = ItemID("series:" + libraryID + ":" + layout.SeriesPath)
	}
	if layout.Year > 0 {
		// The year in the id too, or the remake's row is the original's.
		id = ItemID(fmt.Sprintf("series:%s:%s (%d)", libraryID, layout.Series, layout.Year))
	}
	var year any
	if layout.Year > 0 {
		year = layout.Year
	}
	// The folder is stored, so the next scan finds this by path rather than
	// making the same guess about the name again.
	// Dated from the folder, not from the scan. A container stamped `now` is a
	// decade-old show reported as added today: seven of them — Absentia, London
	// Has Fallen, The Garden of Sinners — sat at the top of Recently Added for
	// no reason but the moment their row happened to be written.
	_, err = tx.Exec(`
		INSERT INTO item (id, type, name, sort_name, library_id, path, production_year, is_folder, date_created)
		VALUES (?, 'Series', ?, ?, ?, ?, ?, 1, ?)
		ON CONFLICT(id) DO NOTHING`,
		id, layout.Series, layout.Series, libraryID, nullString(layout.SeriesPath), year,
		folderDate(layout.SeriesPath))
	return id, err
}

// yearApart says two folders side by side are two shows: both are there, and
// only one's name gives a year. "Dark Matter" is not more of "Dark Matter
// (2015)". One show in two such folders is folded again once it is matched.
func yearApart(a, b string) bool {
	if a == "" || b == "" || folderYear.MatchString(a) == folderYear.MatchString(b) {
		return false
	}
	_, errA := os.Stat(a)
	_, errB := os.Stat(b)
	return errA == nil && errB == nil
}

// ensureSeason does the same for the season beneath it: the one kept for the file's folder,
// the one of that name, the one of that number whose own folder is gone or was never known,
// or a new one. By name alone a season somebody had renamed was made again beside it, and of
// two called "Season 1" either could take the file.
func ensureSeason(tx *sql.Tx, libraryID, seriesID string, layout Layout) (string, error) {
	if id, err := seasonOfFolder(tx, seriesID, layout); id != "" || err != nil {
		return id, err
	}
	name := "Season Unknown"
	switch {
	case layout.Season == 0:
		name = "Specials"
	case layout.Season > 0:
		name = fmt.Sprintf("Season %d", layout.Season)
	}

	var id string
	err := tx.QueryRow(
		`SELECT id FROM item WHERE type = 'Season' AND parent_id = ? AND name = ?`,
		seriesID, name,
	).Scan(&id)
	if err == nil {
		return id, nil
	}
	if err != sql.ErrNoRows {
		return "", err
	}
	if id, err := seasonOfNumber(tx, seriesID, layout); id != "" || err != nil {
		return id, err
	}

	id = ItemID("season:" + seriesID + ":" + name)
	var index any
	if layout.Season >= 0 {
		index = layout.Season
	}
	_, err = tx.Exec(`
		INSERT INTO item (
			id, type, name, sort_name, library_id, parent_id, series_id,
			index_number, is_folder, date_created
		) VALUES (?, 'Season', ?, ?, ?, ?, ?, ?, 1, ?)
		ON CONFLICT(id) DO NOTHING`,
		id, name, name, libraryID, seriesID, seriesID, index,
		folderDate(layout.SeriesPath))
	return id, err
}

// seasonOfFolder is the season kept for the folder a file is in, or for one above it: its
// number is the file's, or it has none, like "Book One - Water".
func seasonOfFolder(tx *sql.Tx, seriesID string, layout Layout) (string, error) {
	if layout.SeriesPath == "" {
		return "", nil
	}
	for dir := layout.Folder; strings.HasPrefix(dir, layout.SeriesPath+"/"); dir = filepath.Dir(dir) {
		var id string
		err := tx.QueryRow(`SELECT id FROM item WHERE type = 'Season' AND parent_id = ? AND path = ?
			AND (index_number IS NULL OR index_number = ?) LIMIT 1`, seriesID, dir, layout.Season).Scan(&id)
		if err != sql.ErrNoRows {
			return id, err
		}
	}
	return "", nil
}

// seasonOfNumber is the season of that number under another name. For a file in a folder of its
// own under the show, not one whose folder is there: that is another part of the season, or
// another cut.
func seasonOfNumber(tx *sql.Tx, seriesID string, layout Layout) (string, error) {
	if layout.Season < 0 {
		return "", nil
	}
	apart := layout.Folder != "" && layout.Folder != layout.SeriesPath
	rows, err := tx.Query(`SELECT id, COALESCE(path, '') FROM item
		WHERE type = 'Season' AND parent_id = ? AND index_number = ? ORDER BY date_created, id`, seriesID, layout.Season)
	if err != nil {
		return "", err
	}
	defer rows.Close()
	for rows.Next() {
		var id, path string
		if err := rows.Scan(&id, &path); err != nil {
			return "", err
		}
		if !apart || path == "" || safefs.Gone(path) {
			return id, nil
		}
	}
	return "", rows.Err()
}
