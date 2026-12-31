package store

// CollectionsOf is every collection holding the item that says the titles in
// it belong together — franchise collections first, then the rest by name.
// Theme collections are left out: "Another World" gathers sixteen isekai shows
// by keyword, and read as a franchise it put all of them at the head of each
// one's Related on the app. So are the lists made by a rule: smart collections and
// the women creators'.
//
// The app asks this rather than walking its cache, which records a show's
// library as its parent and no collection at all — so the franchise strip
// had never found a show's collection.
func (s *Store) CollectionsOf(itemID string) ([]string, error) {
	rows, err := s.DB.Query(`
		SELECT b.id FROM link l JOIN item b ON b.id = l.parent_id AND b.type = 'BoxSet'
		WHERE l.child_id = ?
		  AND NOT EXISTS (SELECT 1 FROM item_value t WHERE t.item_id = b.id AND t.kind IN ('theme', 'smart:rules', 'women_creators'))
		ORDER BY EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = b.id AND v.kind = 'anilist:franchise') DESC,
		         b.name`, itemID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	ids := []string{}
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		ids = append(ids, id)
	}
	return ids, rows.Err()
}
