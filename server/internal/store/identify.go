package store

// Identification is what the client learned from a metadata provider.
type Identification struct {
	Name        string
	Year        *int
	ProviderIDs map[string]string
}

// ApplyIdentification writes a corrected match onto an item.
//
// One transaction: a title changed without its provider ids, or ids written
// against a name that failed to save, is a half-identified item that looks
// finished. Provider ids live in item_value under a `provider:` kind rather than
// in a new table — the shape already exists, and this is the first thing in this
// server that has ever needed them.
func (s *Store) ApplyIdentification(itemID string, id Identification) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()

	var exists int
	if err := tx.QueryRow(`SELECT count(*) FROM item WHERE id = ?`, itemID).Scan(&exists); err != nil {
		return err
	}
	if exists == 0 {
		return ErrNoItem
	}

	if err := keepSeasonName(tx, itemID, &id); err != nil {
		return err
	}
	var oldTmdb string
	if err := tx.QueryRow(`SELECT COALESCE(max(value), '') FROM item_value WHERE item_id = ? AND kind = 'provider:Tmdb'`, itemID).Scan(&oldTmdb); err != nil {
		return err
	}

	if id.Name != "" {
		// sort_name follows the name. Leaving the old one behind would file the
		// corrected title under the wrong letter, which is the sort of quiet
		// wrongness that outlives the person who noticed the title was bad.
		if _, err := tx.Exec(
			`UPDATE item SET name = ?, sort_name = ? WHERE id = ?`,
			id.Name, id.Name, itemID,
		); err != nil {
			return err
		}
	}
	if id.Year != nil {
		if _, err := tx.Exec(
			`UPDATE item SET production_year = ? WHERE id = ?`, *id.Year, itemID,
		); err != nil {
			return err
		}
	}

	// Replaced, not merged: identifying means what was there is wrong.
	if _, err := tx.Exec(
		`DELETE FROM item_value WHERE item_id = ? AND kind LIKE 'provider:%'`, itemID,
	); err != nil {
		return err
	}
	for key, value := range id.ProviderIDs {
		if key == "" || value == "" {
			continue
		}
		if _, err := tx.Exec(
			`INSERT OR REPLACE INTO item_value (item_id, kind, value) VALUES (?,?,?)`,
			itemID, "provider:"+key, value,
		); err != nil {
			return err
		}
	}
	// The description, studios and cast follow. See rematch.go.
	if tmdb := id.ProviderIDs["Tmdb"]; tmdb != "" {
		how := MatchChecked
		if tmdb != oldTmdb {
			how = MatchChanged
		}
		if _, err := tx.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = ?`, itemID, MatchRefreshKind); err != nil {
			return err
		}
		if _, err := tx.Exec(`INSERT INTO item_value (item_id, kind, value)
			SELECT id, ?, ? FROM item WHERE id = ? AND type IN ('Movie', 'Series')`, MatchRefreshKind, how, itemID); err != nil {
			return err
		}
	}
	return tx.Commit()
}
