package scanner

import (
	"database/sql"
	"log/slog"

	"lumiere-server/internal/store"
)

// settleSeasons puts every episode under a show that is there, and gives a season its folder's
// number and one row. See store/seasonrows.go.
func settleSeasons(db *sql.DB, log *slog.Logger) (int, error) {
	settled, err := findLostShows(db, log)
	if err != nil {
		return 0, err
	}
	s := &store.Store{DB: db}
	renumbered, err := s.RenumberSeasons()
	if err != nil {
		return settled, err
	}
	merged, err := s.FoldSeasons()
	if err != nil {
		return settled + renumbered, err
	}
	if renumbered+merged > 0 {
		log.Info("repair: seasons listed once, with their folder's number", "renumbered", renumbered, "merged", merged)
	}
	return settled + renumbered + merged, nil
}

// lostEpisode is an episode whose show is not in the library any more.
type lostEpisode struct {
	id, path, library, root, season string
	number                          sql.NullInt64
}

func lostEpisodes(db *sql.DB) ([]lostEpisode, error) {
	rows, err := db.Query(`SELECT e.id, e.path, e.library_id, f.path, COALESCE(e.season_id, ''), e.parent_index_number
		FROM item e JOIN item f ON f.id = e.library_id AND COALESCE(f.path, '') <> ''
		WHERE e.type = 'Episode' AND COALESCE(e.path, '') <> '' AND COALESCE(e.series_id, '') <> ''
		  AND NOT EXISTS (SELECT 1 FROM item s WHERE s.id = e.series_id AND s.type = 'Series')`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []lostEpisode
	for rows.Next() {
		var e lostEpisode
		if err := rows.Scan(&e.id, &e.path, &e.library, &e.root, &e.season, &e.number); err != nil {
			return nil, err
		}
		out = append(out, e)
	}
	return out, rows.Err()
}

// CountLostEpisodes is how many are left. The trial guards it at zero.
func CountLostEpisodes(db *sql.DB) (int, error) {
	lost, err := lostEpisodes(db)
	return len(lost), err
}

// findLostShows files them again by their folders, in the show that is there or a new one.
// Without a show they were on no page: The Paper's tenth episode, Colin From Accounts' 2x01.
func findLostShows(db *sql.DB, log *slog.Logger) (int, error) {
	lost, err := lostEpisodes(db)
	if err != nil || len(lost) == 0 {
		return 0, err
	}
	tx, err := db.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	found := 0
	for _, e := range lost {
		layout := Describe(e.root, e.path)
		if layout.Kind != KindEpisode {
			continue
		}
		if e.number.Valid {
			layout.Season = int(e.number.Int64)
		}
		show, err := ensureSeries(tx, e.library, layout)
		if err != nil {
			return 0, err
		}
		season, err := ensureSeason(tx, e.library, show, layout)
		if err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET parent_id = ?2, season_id = ?2, season_name = NULL, series_id = ?3,
			series_name = (SELECT name FROM item WHERE id = ?3) WHERE id = ?1`, e.id, season, show); err != nil {
			return 0, err
		}
		found++
		// The season it was in, under no show and with nothing in it now.
		var over int
		if err := tx.QueryRow(`SELECT count(*) FROM item z WHERE z.id = ? AND z.type = 'Season'
			AND NOT EXISTS (SELECT 1 FROM item s WHERE s.id = z.parent_id AND s.type = 'Series')
			AND NOT EXISTS (SELECT 1 FROM item c WHERE c.parent_id = z.id OR c.season_id = z.id)`, e.season).Scan(&over); err != nil {
			return 0, err
		}
		if over == 0 {
			continue
		}
		if err := store.Forget(tx, e.season); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`DELETE FROM item WHERE id = ?`, e.season); err != nil {
			return 0, err
		}
	}
	if found > 0 {
		log.Info("repair: episodes given their show again", "episodes", found)
	}
	return found, tx.Commit()
}

// rename gives an item a name, unless somebody gave it one.
func rename(tx *sql.Tx, id, name string) error {
	_, err := tx.Exec(`UPDATE item SET name = ?1, sort_name = ?1 WHERE id = ?2 AND NOT EXISTS
		(SELECT 1 FROM item_value l WHERE l.item_id = ?2 AND l.kind IN ('lock:name', 'lock:*'))`, name, id)
	return err
}
