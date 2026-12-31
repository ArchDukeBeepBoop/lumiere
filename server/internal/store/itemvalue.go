package store

import (
	"database/sql"
	"errors"
)

// ItemValue is one kept value of an item, "" for none.
func (s *Store) ItemValue(id, kind string) (string, error) {
	var v string
	err := s.DB.QueryRow(`SELECT value FROM item_value WHERE item_id = ? AND kind = ?`, id, kind).Scan(&v)
	if errors.Is(err, sql.ErrNoRows) {
		return "", nil
	}
	return v, err
}

// ItemValues are all an item's kept values of one kind.
func (s *Store) ItemValues(id, kind string) ([]string, error) {
	return s.ids(`SELECT value FROM item_value WHERE item_id = ? AND kind = ? ORDER BY value`, id, kind)
}
