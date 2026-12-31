package scanner

import (
	"database/sql"
	"log/slog"
	"path/filepath"

	"lumiere-server/internal/store"
)

// mergeDuplicateSeries folds a scanner-made show into the one it belongs to.
//
// Matched on the folder, which is the identity the scanner should have used in
// the first place: two series rows whose episodes live under the same directory
// are one show. The posterless copy loses.
func mergeDuplicateSeries(db *sql.DB, log *slog.Logger) error {
	merges, err := duplicateSeries(db)
	if err != nil {
		return err
	}
	for _, m := range merges {
		tx, err := db.Begin()
		if err != nil {
			return err
		}
		// The episodes move first, then the seasons, then the empty shell goes.
		if _, err := tx.Exec(
			`UPDATE item SET series_id = ? WHERE series_id = ?`, m.keep, m.dupe); err != nil {
			tx.Rollback()
			return err
		}
		if _, err := tx.Exec(
			`UPDATE item SET parent_id = ? WHERE parent_id = ? AND type = 'Season'`,
			m.keep, m.dupe); err != nil {
			tx.Rollback()
			return err
		}
		if err := store.ReplaceMember(tx, m.dupe, m.keep); err != nil {
			tx.Rollback()
			return err
		}
		if err := store.Forget(tx, m.dupe); err != nil {
			tx.Rollback()
			return err
		}
		if _, err := tx.Exec(`DELETE FROM item WHERE id = ?`, m.dupe); err != nil {
			tx.Rollback()
			return err
		}
		if err := tx.Commit(); err != nil {
			return err
		}
		log.Info("repair: merged duplicate series", "into", m.keep)
	}
	return nil
}

type sameShow struct{ dupe, keep string }

// duplicateSeries pairs each show without artwork, the scanned one, with the show
// that has some and whose folder holds an episode of it. The folder itself, so
// "Rurouni Kenshin" does not claim "Rurouni Kenshin (2023)", whose path it merely
// begins. Climbed from the episodes: asked of the database, every show was
// compared with every other, 18 seconds of each scan.
func duplicateSeries(db *sql.DB) ([]sameShow, error) {
	pictured := map[string]string{} // folder → show
	if err := eachPair(db, `SELECT path, id FROM item s WHERE type = 'Series' AND path <> ''
		AND EXISTS (SELECT 1 FROM image g WHERE g.item_id = s.id) ORDER BY id DESC`,
		func(path, id string) { pictured[path] = id }); err != nil {
		return nil, err
	}
	var pairs []sameShow
	settled := map[string]bool{}
	err := eachPair(db, `SELECT s.id, e.path FROM item s CROSS JOIN item e ON e.series_id = s.id
		WHERE s.type = 'Series' AND e.path <> ''
		  AND NOT EXISTS (SELECT 1 FROM image g WHERE g.item_id = s.id) ORDER BY s.id, e.path`,
		func(dupe, path string) {
			for dir := filepath.Dir(path); !settled[dupe] && len(dir) > 1; dir = filepath.Dir(dir) {
				if keep := pictured[dir]; keep != "" {
					settled[dupe] = true
					pairs = append(pairs, sameShow{dupe, keep})
				}
			}
		})
	return pairs, err
}

func eachPair(db *sql.DB, query string, do func(a, b string)) error {
	rows, err := db.Query(query)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var a, b string
		if err := rows.Scan(&a, &b); err != nil {
			return err
		}
		do(a, b)
	}
	return rows.Err()
}
