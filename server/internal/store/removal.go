package store

import (
	"database/sql"
	"time"
)

// Removal: taking something out of the library, with or without its file.
//
// Two operations, deliberately unlike each other. *Remove* moves the row into
// removed_item — the file is untouched, every query stops seeing it, and
// Restore puts it back exactly. *Delete* sends the file to the Trash and drops
// the row for good. Both cascade: a series takes its seasons and episodes, a
// season its episodes, because a show with no episodes is not something
// anyone meant to keep.
//
// This is the one place the app touches media on disk. It was designed never
// to, and that stance is now a switch rather than a rule — see the client's
// Preference.allowsDeletion — but the server still refuses to unlink: the
// Trash is where a mistake can be undone.

// Descendants lists an item and everything under it, deepest last.
func (s *Store) Descendants(id string) ([]string, error) {
	ids := []string{id}
	frontier := []string{id}
	for len(frontier) > 0 {
		var next []string
		for _, parent := range frontier {
			rows, err := s.DB.Query(`
				SELECT id FROM item
				WHERE parent_id = ? OR series_id = ? OR season_id = ?`, parent, parent, parent)
			if err != nil {
				return nil, err
			}
			for rows.Next() {
				var child string
				if err := rows.Scan(&child); err != nil {
					rows.Close()
					return nil, err
				}
				if child != parent && !contains(ids, child) {
					ids = append(ids, child)
					next = append(next, child)
				}
			}
			if err := rows.Err(); err != nil {
				return nil, err
			}
			rows.Close()
		}
		frontier = next
	}
	return ids, nil
}

func contains(list []string, s string) bool {
	for _, v := range list {
		if v == s {
			return true
		}
	}
	return false
}

// Remove takes an item and its descendants out of the library, keeping the
// files. Returns how many rows moved.
func (s *Store) Remove(id string) (int, error) {
	// Everything in a library is beneath it.
	if library, err := s.ids(`SELECT id FROM item WHERE id = ? AND type = 'CollectionFolder'`, id); err != nil || len(library) > 0 {
		return 0, err
	}
	ids, err := s.Descendants(id)
	if err != nil {
		return 0, err
	}
	emptied, err := s.emptiedBy(ids)
	if err != nil {
		return 0, err
	}
	ids = append(ids, emptied...)
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	now := time.Now().UTC().Format(time.RFC3339)
	moved := 0
	for _, itemID := range ids {
		row, err := rowJSON(tx, itemID)
		if err != nil {
			return 0, err
		}
		if row == "" {
			continue
		}
		if _, err := tx.Exec(`
			INSERT OR REPLACE INTO removed_item (id, removed_at, row) VALUES (?, ?, ?)`,
			itemID, now, row); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`DELETE FROM item WHERE id = ?`, itemID); err != nil {
			return 0, err
		}
		moved++
	}
	return moved, tx.Commit()
}

// Restore puts a removed item back, with whatever was removed with it in the same act and
// the show it belongs to. Returns how many rows came back.
func (s *Store) Restore(id string) (int, error) {
	batch, err := s.removedWith(id)
	if err != nil {
		return 0, err
	}
	if len(batch) == 0 {
		return 0, sql.ErrNoRows
	}
	if batch, err = s.withContainers(batch); err != nil {
		return 0, err
	}

	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	restored := 0
	for _, r := range batch {
		if err := insertRow(tx, "INSERT OR REPLACE", "item", r.fields); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`DELETE FROM removed_item WHERE id = ?`, r.id); err != nil {
			return 0, err
		}
		restored++
	}
	return restored, tx.Commit()
}

// Removed lists what can be restored: the top of each cascade, newest first.
type RemovedItem struct {
	ID        string `json:"Id"`
	Name      string `json:"Name"`
	Type      string `json:"Type"`
	Path      string `json:"Path,omitempty"`
	RemovedAt string `json:"RemovedAt"`
	// Members is how many rows went with it.
	Members int `json:"Members"`
	// Folder is the library folder it was in, for telling the rooms apart.
	Folder string `json:"-"`
}

func (s *Store) Removed() ([]RemovedItem, error) {
	all, err := s.removedRows(`ORDER BY removed_at DESC, id`)
	if err != nil {
		return nil, err
	}
	byID := map[string]removedRow{}
	for _, r := range all {
		byID[r.id] = r
	}
	// Counted under the top of the cascade each went with.
	members := map[string]int{}
	for _, r := range all {
		top := r
		for {
			up, ok := top.above(byID)
			if !ok || up.at != r.at {
				break
			}
			top = up
		}
		members[top.id]++
	}
	var out []RemovedItem
	for _, r := range all {
		if _, under := r.above(byID); under {
			continue
		}
		out = append(out, RemovedItem{
			ID: r.id, Name: r.text("name"), Type: r.text("type"), Path: r.text("path"), RemovedAt: r.at,
			Members: members[r.id], Folder: r.text("library_id"),
		})
	}
	return out, nil
}

// Purge drops rows and everything hanging off them. The files are the
// caller's business — see media.Trash.
func (s *Store) Purge(ids []string) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, id := range ids {
		if err := Forget(tx, id); err != nil {
			return err
		}
		for _, q := range []string{
			`DELETE FROM user_data WHERE item_id = ?`,
			`DELETE FROM play_session WHERE item_id = ?`,
			`DELETE FROM link WHERE ? IN (child_id, parent_id)`,
			`DELETE FROM item WHERE id = ?`,
			`DELETE FROM removed_item WHERE id = ?`,
		} {
			if _, err := tx.Exec(q, id); err != nil {
				return err
			}
		}
	}
	return tx.Commit()
}

// rowJSON reads one item row as a JSON object of column -> value.
func rowJSON(tx *sql.Tx, id string) (string, error) {
	rows, err := tx.Query(`SELECT * FROM item WHERE id = ?`, id)
	if err != nil {
		return "", err
	}
	// The copy kept of a removed item is made from this: nothing read is not an empty row.
	read, err := jsonRows(rows)
	if err != nil {
		return "", err
	}
	if len(read) == 0 {
		return "", sql.ErrNoRows
	}
	return read[0], nil
}
