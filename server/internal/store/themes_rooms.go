package store

// ThemeCollectionInfo is one theme collection: its id, its theme, and the
// library it was filed in ("" for the main room's).
type ThemeCollectionInfo struct {
	ID, Slug, Library string
}

// AllThemeCollections lists every theme collection, so a pass can take away
// the ones whose theme has left its room's list. ok is false when the read
// failed: nothing may be removed on a list that was never read.
func (s *Store) AllThemeCollections() (out []ThemeCollectionInfo, ok bool) {
	rows, err := s.DB.Query(`SELECT i.id, v.value, COALESCE(i.library_id, '') FROM item i
		JOIN item_value v ON v.item_id = i.id AND v.kind = 'theme' WHERE i.type = 'BoxSet'`)
	if err != nil {
		return nil, false
	}
	defer rows.Close()
	for rows.Next() {
		var c ThemeCollectionInfo
		if rows.Scan(&c.ID, &c.Slug, &c.Library) != nil {
			return nil, false
		}
		out = append(out, c)
	}
	return out, rows.Err() == nil
}
