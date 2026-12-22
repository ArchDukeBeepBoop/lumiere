package store

// ForgetUnheldLibraries drops the catalogue of library folders no library
// holds any more (2026-12-21). Removing a folder from a library used to leave
// its rows behind under the old folder id: 243 titles from a Videos folder
// that no longer belonged to any library sat in the database, unseen by the
// apps, until this.
//
// Two guards. If no library folder can be read, nothing is touched: no answer
// is not "no libraries". A row with any watch history — played, a place,
// a play count or a star, on it or inside it — is not deleted: its library is cleared, so the
// orphan pass adopts it or sends it to Removed Items, restorable. Nothing on
// disk is touched.
func (s *Store) ForgetUnheldLibraries() (forgotten, handedOver int, err error) {
	var held int
	if err := s.DB.QueryRow(`SELECT COUNT(*) FROM library_folder`).Scan(&held); err != nil || held == 0 {
		return 0, 0, err
	}
	const unheld = `item.library_id IS NOT NULL AND item.library_id <> ''
		AND item.library_id NOT IN (SELECT folder_id FROM library_folder)
		AND item.library_id NOT IN (SELECT view_id FROM library_folder)`
	// A folder is kept for what is inside it: a show with one watched episode
	// stays with that episode, and its season too.
	const history = `item.id IN (
		WITH RECURSIVE seen(id) AS (
			SELECT u.item_id FROM user_data u
			WHERE u.played = 1 OR u.position_ticks > 0 OR u.play_count > 0 OR u.is_favorite = 1
			UNION
			SELECT p.id FROM seen JOIN item c ON c.id = seen.id
			JOIN item p ON p.id IN (c.series_id, c.season_id, c.parent_id))
		SELECT id FROM seen)`
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, 0, err
	}
	defer tx.Rollback()
	res, err := tx.Exec(`UPDATE item SET library_id = NULL WHERE ` + unheld + ` AND ` + history)
	if err != nil {
		return 0, 0, err
	}
	n, _ := res.RowsAffected()
	handedOver = int(n)
	doomed := `SELECT id FROM item WHERE ` + unheld
	for _, stmt := range []string{
		`DELETE FROM image WHERE item_id IN (` + doomed + `)`,
		`DELETE FROM stream WHERE item_id IN (` + doomed + `)`,
		`DELETE FROM item_value WHERE item_id IN (` + doomed + `)`,
		`DELETE FROM mkv_segment WHERE item_id IN (` + doomed + `)`,
		`DELETE FROM user_data WHERE item_id IN (` + doomed + `)`,
	} {
		if _, err := tx.Exec(stmt); err != nil {
			return 0, 0, err
		}
	}
	res, err = tx.Exec(`DELETE FROM item WHERE ` + unheld)
	if err != nil {
		return 0, 0, err
	}
	n, _ = res.RowsAffected()
	forgotten = int(n)
	return forgotten, handedOver, tx.Commit()
}
