package scanner

import (
	"database/sql"
	"log/slog"

	"lumiere-server/internal/store"
)

// seatNamedSpecials moves files that name themselves specials into season 0.
//
// `Bookworm/Season 2/Bookworm - Special 1 - Side Story.mkv` was filed as
// season 2 episode 1, beside the real episode 1: two episodes with one number
// and the season out of order. The layout
// now reads these as specials (see store.ParseSpecial); this moves the rows it
// filed before, made a Specials season where the show had none. Each move is
// logged as the other reseats are, so it can be traced.
func seatNamedSpecials(db *sql.DB, log *slog.Logger) (int, error) {
	rows, err := db.Query(`
		SELECT e.id, e.path, e.series_id, COALESCE(s.library_id, ''), COALESCE(s.path, '')
		FROM item e
		JOIN item s ON s.id = e.series_id AND s.type = 'Series'
		LEFT JOIN item z ON z.id = e.season_id AND z.type = 'Season'
		WHERE e.type = 'Episode' AND e.extra_type IS NULL AND e.path IS NOT NULL
		  AND COALESCE(e.parent_index_number, -1) <> 0
		  -- A numbered season, or none. A folder someone named — "OVA",
		  -- "Picture Drama", "Specials 2 - Excellent" — is their own grouping
		  -- of these, and folding it into one Specials season would undo it.
		  AND (z.id IS NULL OR z.name GLOB 'Season [0-9]*')`)
	if err != nil {
		return 0, err
	}
	type move struct {
		id, series, library, seriesPath string
		number                          int
	}
	var moves []move
	for rows.Next() {
		var m move
		var path string
		if err := rows.Scan(&m.id, &path, &m.series, &m.library, &m.seriesPath); err != nil {
			rows.Close()
			return 0, err
		}
		if n, ok := store.ParseSpecial(path); ok {
			m.number = n
			moves = append(moves, m)
		}
	}
	rows.Close()
	if len(moves) == 0 {
		return 0, rows.Err()
	}
	tx, err := db.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for _, m := range moves {
		season, err := ensureSeason(tx, m.library, m.series, Layout{Season: 0, SeriesPath: m.seriesPath})
		if err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`
			INSERT INTO repair_log (step, item_id, season_id, parent_id, parent_index_number, at)
			SELECT 'special', id, season_id, parent_id, parent_index_number, datetime('now') FROM item WHERE id = ?`, m.id); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`
			UPDATE item SET season_id = ?, parent_id = ?, parent_index_number = 0, index_number = ?,
			       season_name = 'Specials'
			WHERE id = ?`, season, season, m.number, m.id); err != nil {
			return 0, err
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	log.Info("repair: moved named specials into Specials", "episodes", len(moves))
	return len(moves), nil
}
