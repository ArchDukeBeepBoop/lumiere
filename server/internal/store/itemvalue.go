package store

// ItemValue reads one kind of value on an item, or "".
func (s *Store) ItemValue(id, kind string) string {
	var v string
	s.DB.QueryRow(`SELECT value FROM item_value WHERE item_id = ? AND kind = ?`, id, kind).Scan(&v)
	return v
}
