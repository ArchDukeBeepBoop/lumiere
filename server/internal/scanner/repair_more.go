package scanner

import (
	"database/sql"
	"log/slog"
)

// Split from repair.go for the 300-line rule.

// scanEpoch is the moment the scanner first ran here. A show or season dated
// after it was made by the scanner, from its folder's date.
const scanEpoch = "2026-09-09T02:00:00Z"

// datedByFirstEpisode makes a show or season as old as its first episode. Its folder's date is
// the last time a file in it was replaced, which put shows made smaller back into Recently
// Added. Files keep the date they were added with: see addedAt.
func datedByFirstEpisode(db *sql.DB, log *slog.Logger) error {
	res, err := db.Exec(`
		WITH first AS MATERIALIZED (
			SELECT parent.id, MIN(child.date_created) AS added
			FROM item parent
			-- By whichever link they carry: a "Season Unknown" holds episodes that
			-- name another show as theirs.
			JOIN item child ON child.series_id = parent.id OR child.season_id = parent.id OR child.parent_id = parent.id
			WHERE parent.type IN ('Series', 'Season') AND parent.date_created > ?
			  AND child.type = 'Episode' AND child.extra_type IS NULL AND child.date_created <> ''
			GROUP BY parent.id
			HAVING parent.date_created > MIN(child.date_created)
		)
		UPDATE item SET date_created = first.added FROM first WHERE item.id = first.id`, scanEpoch)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n > 0 {
		log.Info("repair: shows dated by their first episode", "rows", n)
	}
	return nil
}

// dropPhantomSeries removes a show the scanner invented for a film.
//
// An `EXTRA` folder beside four films read as a season, so a series was built
// for a folder whose contents were already catalogued as movies — and it then
// sat in Recently Added with no artwork, which is how it was noticed.
//
// Narrow on purpose. Only in a library Jellyfin calls `movies`, only with no
// artwork of its own, and only where every child it has is already marked as a
// supplement — a series with a real episode under it is a real series, whatever
// library it landed in.
func dropPhantomSeries(db *sql.DB, log *slog.Logger) error {
	rows, err := db.Query(`
		SELECT s.id, s.name FROM item s
		WHERE s.type = 'Series'
		  AND NOT EXISTS (SELECT 1 FROM image g WHERE g.item_id = s.id)
		  AND EXISTS (
			SELECT 1 FROM library_folder lf
			JOIN item v ON v.id = lf.view_id
			WHERE lf.folder_id = s.library_id AND v.collection_type = 'movies'
		  )
		  AND NOT EXISTS (
			SELECT 1 FROM item child
			WHERE child.series_id = s.id AND child.type = 'Episode'
			  AND child.extra_type IS NULL
		  )`)
	if err != nil {
		return err
	}
	type phantom struct{ id, name string }
	var phantoms []phantom
	for rows.Next() {
		var p phantom
		if err := rows.Scan(&p.id, &p.name); err != nil {
			rows.Close()
			return err
		}
		phantoms = append(phantoms, p)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return err
	}

	for _, p := range phantoms {
		tx, err := db.Begin()
		if err != nil {
			return err
		}
		// The supplements stay — they are real files and correctly marked. Only
		// their invented parentage goes, so they hang off the folder they are
		// actually in rather than a show that does not exist.
		if _, err := tx.Exec(
			`UPDATE item SET series_id = NULL WHERE series_id = ?`, p.id); err != nil {
			tx.Rollback()
			return err
		}
		if _, err := tx.Exec(
			`DELETE FROM item WHERE type = 'Season' AND parent_id = ?`, p.id); err != nil {
			tx.Rollback()
			return err
		}
		if _, err := tx.Exec(`DELETE FROM item WHERE id = ?`, p.id); err != nil {
			tx.Rollback()
			return err
		}
		if err := tx.Commit(); err != nil {
			return err
		}
		log.Info("repair: dropped a series invented for a film", "series", p.id)
	}
	return nil
}
