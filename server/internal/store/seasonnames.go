package store

import "database/sql"

// keepSeasonName drops the title and year from a match applied to a season.
//
// A season identified by hand is matched to its *show*, and the match arrives
// carrying the show's title and year. Written onto the season, that renamed
// The Apothecary Diaries' third season to "The Apothecary Diaries", and the
// season list lost its "Season 3". A season keeps its own name; the match is
// for its poster and its episodes (see api.enrichSeason).
func keepSeasonName(tx *sql.Tx, itemID string, id *Identification) error {
	var kind string
	if err := tx.QueryRow(`SELECT type FROM item WHERE id = ?`, itemID).Scan(&kind); err != nil {
		return err
	}
	if kind == "Season" {
		id.Name, id.Year = "", nil
	}
	return nil
}

// RenameSeasonsCalledLikeShow gives back "Season N" to numbered seasons that
// identification renamed to their show's title — The Apothecary Diaries' third
// season, and seven others. ApplyIdentification no longer does this; this
// undoes what it did. A season someone named themselves is left alone: only
// an exact copy of the show's own name is put back.
func (s *Store) RenameSeasonsCalledLikeShow() (int, error) {
	result, err := s.DB.Exec(`
		UPDATE item SET name = 'Season ' || index_number, sort_name = 'Season ' || index_number
		WHERE type = 'Season' AND index_number > 0
		  AND name = (SELECT p.name FROM item p WHERE p.id = item.parent_id AND p.type = 'Series')
		  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = item.id AND l.kind IN ('lock:name', 'lock:*'))`)
	if err != nil {
		return 0, err
	}
	n, _ := result.RowsAffected()
	return int(n), nil
}
