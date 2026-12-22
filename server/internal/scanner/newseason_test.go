package scanner

import "testing"

// regression: a new episode had no season until the next repair pass.
//
// The scanner made the season and set it as the episode's parent, but never
// wrote season_id — the link seasons are listed by. Every new episode (25 on
// 2026-11-11 alone, Sasaki and Peeps 2x06 among them) was missing from its
// season until the hourly seat repair filled the link in.
func TestNewEpisodeIsInItsSeasonStraightAway(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Show/Season 2/Show - 2x06 - Feast.mkv")
	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	var seasonID, parentID, seasonIndex string
	err := s.Store.DB.QueryRow(`
		SELECT COALESCE(e.season_id, ''), COALESCE(e.parent_id, ''), COALESCE(z.index_number, '')
		FROM item e LEFT JOIN item z ON z.id = e.season_id
		WHERE e.type = 'Episode'`).Scan(&seasonID, &parentID, &seasonIndex)
	if err != nil {
		t.Fatal(err)
	}
	if seasonID == "" || seasonID != parentID {
		t.Fatalf("season_id = %q, parent = %q: the episode is not in its season", seasonID, parentID)
	}
	if seasonIndex != "2" {
		t.Errorf("seated in season %q, want 2", seasonIndex)
	}
}
