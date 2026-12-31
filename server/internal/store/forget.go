package store

import "database/sql"

// What is known about a title is kept in a dozen tables, by its id. Each pass that dropped
// a title cleared the tables it knew of, and 3,000 rows were left of titles long gone. This
// is the one list.

// Execer is a database or a transaction.
type Execer interface {
	Exec(query string, args ...any) (sql.Result, error)
}

type titleTable struct{ table, keyCols string }

// titleTables hold what is known of a title, each with the columns after item_id that
// complete its key. Not user_data: a file may come back, and what was watched of it is kept
// until its title is deleted by hand.
var titleTables = []titleTable{
	{"image", "kind, idx"},
	{"stream", "idx"},
	{"item_value", "kind, value"},
	{"person", "person_id, type, role"},
	{"chapter", "idx"},
	{"segment", "type, start_ticks"},
	{"mkv_segment", ""},
	{"mkv_link", "position"},
	{"loudness", ""},
	{"standing", ""},
	{"file_check", ""},
	{"artist_photo", ""},
	{"subtitle_queue", "language"},
}

// Forget drops everything known about a title but what was watched of it.
func Forget(db Execer, id string) error {
	return forgetWhere(db, `item_id = ?`, id)
}

func forgetWhere(db Execer, which string, args ...any) error {
	for _, t := range titleTables {
		if _, err := db.Exec(`DELETE FROM `+t.table+` WHERE `+which, args...); err != nil {
			return err
		}
	}
	return nil
}

// ReplaceMember puts one title where another was, in every collection and playlist that
// held it. Deleted first, the other leaves them a title short.
func ReplaceMember(db Execer, from, to string) error {
	for _, q := range []string{
		`UPDATE OR IGNORE link SET child_id = ?2 WHERE child_id = ?1`,
		`DELETE FROM link WHERE child_id = ?1 AND ?2 <> ''`,
		`UPDATE OR IGNORE watch_order SET item_id = ?2 WHERE item_id = ?1`,
	} {
		if _, err := db.Exec(q, from, to); err != nil {
			return err
		}
	}
	return nil
}

// keepStar makes one title a favourite when the one it takes the place of was.
func keepStar(db Execer, from, to string) error {
	_, err := db.Exec(`INSERT INTO user_data (item_id, is_favorite, updated_at, source)
		SELECT ?2, 1, updated_at, source FROM user_data WHERE item_id = ?1 AND is_favorite = 1
		ON CONFLICT(item_id) DO UPDATE SET is_favorite = 1, updated_at = excluded.updated_at`, from, to)
	return err
}

// SweepLeftovers drops what is held about titles that are neither in the library nor in
// Removed Items. Watch history stays, and a person's picture as long as anyone credits them.
func (s *Store) SweepLeftovers() (int, error) {
	const gone = `item_id NOT IN (SELECT id FROM item UNION ALL SELECT id FROM removed_item)`
	if n, err := s.Count("item"); err != nil || n == 0 {
		return 0, err // an empty library is one that was not read
	}
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	swept := int64(0)
	// The credits first: they say whose pictures are still wanted.
	for _, q := range []string{
		`DELETE FROM person WHERE ` + gone,
		`DELETE FROM image WHERE ` + gone + ` AND item_id NOT IN (SELECT person_id FROM person)`,
		`DELETE FROM play_session WHERE ` + gone,
		`DELETE FROM watch_order WHERE collection_id NOT IN (SELECT id FROM item UNION ALL SELECT id FROM removed_item)`,
		`DELETE FROM link WHERE parent_id NOT IN (SELECT id FROM item UNION ALL SELECT id FROM removed_item)`,
	} {
		res, err := tx.Exec(q)
		if err != nil {
			return 0, err
		}
		n, _ := res.RowsAffected()
		swept += n
	}
	for _, t := range titleTables {
		if t.table == "person" || t.table == "image" {
			continue
		}
		res, err := tx.Exec(`DELETE FROM ` + t.table + ` WHERE ` + gone)
		if err != nil {
			return 0, err
		}
		n, _ := res.RowsAffected()
		swept += n
	}
	return int(swept), tx.Commit()
}

// SetValue makes value the only one of its kind on a title. "" clears it.
func SetValue(db Execer, itemID, kind, value string) error {
	if _, err := db.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = ? AND value <> ?`, itemID, kind, value); err != nil {
		return err
	}
	if value == "" {
		return nil
	}
	_, err := db.Exec(`INSERT OR IGNORE INTO item_value (item_id, kind, value) VALUES (?, ?, ?)`, itemID, kind, value)
	return err
}
