package store

import (
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"time"
)

// Link is membership of a collection or a playlist. See the link table.

// CreateContainer makes a BoxSet or a Playlist in the main room and returns its id.
func (s *Store) CreateContainer(kind, name string, memberIDs []string) (string, error) {
	return s.CreateIn(kind, name, "", memberIDs)
}

// CreateIn makes one inside a private library, which is how the private room's own stay in it.
// All in one step: made in the main room first and then moved, a step that failed left it there.
func (s *Store) CreateIn(kind, name, library string, memberIDs []string) (string, error) {
	if library == unknownFolder {
		return "", errors.New("which library it belongs in could not be read")
	}
	sum := sha256.Sum256([]byte(kind + ":" + name + ":" + time.Now().UTC().String()))
	id := hex.EncodeToString(sum[:16])
	tx, err := s.DB.Begin()
	if err != nil {
		return "", err
	}
	defer tx.Rollback()
	// A collection goes where the others are — see collectionsHome.
	parent, home := library, library
	if library == "" && kind == "BoxSet" {
		parent, home = s.collectionsHome(tx)
	}
	if _, err := tx.Exec(`
		INSERT INTO item (id, type, name, sort_name, is_folder, date_created, parent_id, library_id)
		VALUES (?, ?, ?, ?, 1, ?, NULLIF(?, ''), NULLIF(?, ''))`,
		id, kind, name, name, time.Now().UTC().Format(time.RFC3339), parent, home); err != nil {
		return "", err
	}
	if library != "" {
		if err := SetValue(tx, id, "room:private", "1"); err != nil {
			return "", err
		}
	}
	for i, member := range memberIDs {
		if _, err := tx.Exec(`
			INSERT OR IGNORE INTO link (parent_id, child_id, position) VALUES (?, ?, ?)`,
			id, member, i); err != nil {
			return "", err
		}
	}
	return id, tx.Commit()
}

// AddLinks appends members, after whatever is there.
func (s *Store) AddLinks(parentID string, childIDs []string) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	var last int
	if err := tx.QueryRow(`SELECT COALESCE(MAX(position), -1) FROM link WHERE parent_id = ?`, parentID).Scan(&last); err != nil {
		return err
	}
	for i, child := range childIDs {
		if _, err := tx.Exec(`
			INSERT OR IGNORE INTO link (parent_id, child_id, position) VALUES (?, ?, ?)`,
			parentID, child, last+1+i); err != nil {
			return err
		}
	}
	return tx.Commit()
}

func (s *Store) RemoveLinks(parentID string, childIDs []string) error {
	for _, child := range childIDs {
		if _, err := s.DB.Exec(
			`DELETE FROM link WHERE parent_id = ? AND child_id = ?`, parentID, child); err != nil {
			return err
		}
	}
	return nil
}

// DeleteContainer removes a collection or playlist and its links. The members
// are untouched: this app never deletes media.
func (s *Store) DeleteContainer(id string) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	res, err := tx.Exec(`DELETE FROM item WHERE id = ? AND type IN ('BoxSet', 'Playlist')`, id)
	if err != nil {
		return err
	}
	if n, _ := res.RowsAffected(); n == 0 {
		return ErrNoItem
	}
	if err := Forget(tx, id); err != nil {
		return err
	}
	for _, q := range []string{`DELETE FROM link WHERE parent_id = ?`, `DELETE FROM watch_order WHERE collection_id = ?`,
		`DELETE FROM user_data WHERE item_id = ?`} {
		if _, err := tx.Exec(q, id); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// IsContainer says whether an id is something with links rather than children.
func (s *Store) IsContainer(id string) (bool, error) {
	var n int
	err := s.DB.QueryRow(`SELECT count(*) FROM item WHERE id = ? AND type IN ('BoxSet', 'Playlist')`, id).Scan(&n)
	return n > 0, err
}

// OrderLinks puts a collection's members in the order given: a franchise as it came out, a
// smart collection as its rules sort it. The app reads them so unless told otherwise.
func (s *Store) OrderLinks(parentID string, childIDs []string) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for i, child := range childIDs {
		// Only a place that differs: rules are read again every ten minutes.
		if _, err := tx.Exec(`UPDATE link SET position = ?1 WHERE parent_id = ?2 AND child_id = ?3 AND position IS NOT ?1`,
			i, parentID, child); err != nil {
			return err
		}
	}
	return tx.Commit()
}
