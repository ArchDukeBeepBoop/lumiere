package store

import (
	"os"
	"path/filepath"
	"testing"
)

// aSeason adds a season with these episode numbers, its files in this folder.
func aSeason(t *testing.T, s *Store, id, show, name, path string, number int, files string, episodes ...int) {
	t.Helper()
	if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, sort_name, is_folder, parent_id, series_id, path, index_number)
		VALUES (?1, 'Season', ?2, ?2, 1, ?3, ?3, NULLIF(?4, ''), ?5)`, id, name, show, path, number); err != nil {
		t.Fatal(err)
	}
	for _, n := range episodes {
		file := filepath.Join(files, id+"-"+string(rune('a'+n))+".mkv")
		if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, parent_id, season_id, series_id, season_name, path, index_number, parent_index_number)
			VALUES (?1, 'Episode', 'E', 0, ?2, ?2, ?3, ?4, ?5, ?6, ?7)`, id+"-"+string(rune('a'+n)), id, show, name, file, n, number); err != nil {
			t.Fatal(err)
		}
	}
}

func inSeason(t *testing.T, s *Store, id string) int {
	t.Helper()
	return number(t, s, `SELECT count(*) FROM item WHERE type = 'Episode' AND parent_id = ?1 AND season_id = ?1`, id)
}

// regression: One Piece listed ten of its seasons twice, one of each pair empty.
func TestRegressionASeasonIsListedOnce(t *testing.T) {
	s := testStore(t)
	root := t.TempDir()
	now, before := filepath.Join(root, "Season 13 - Impel Down & Marineford"), filepath.Join(root, "Season 13 - Impel Down")
	os.MkdirAll(now, 0o755)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1), ('c', 'BoxSet', 'C', 1)`)
	aSeason(t, s, "full", "show", "Season 13", before, 13, now, 1, 2, 3)
	aSeason(t, s, "hollow", "show", "Season 13", now, 13, now)
	// Two rows of one season, each with a part of it.
	aSeason(t, s, "some", "show", "Season 2", filepath.Join(root, "S2 before"), 2, now, 1, 2)
	aSeason(t, s, "rest", "show", "Season 2", now+"/none", 2, now, 3, 4, 5)
	// Two cuts of a season, and one somebody named.
	aSeason(t, s, "colour", "show", "Season 1", filepath.Join(root, "Season 1"), 1, now, 1, 2)
	aSeason(t, s, "grey", "show", "Season 1", filepath.Join(root, "Season 1 (Black and White)"), 1, now, 1, 2)
	aSeason(t, s, "mine", "show", "The trial", "", 4, now, 1)
	aSeason(t, s, "other", "show", "Season 4", "", 4, now, 2)
	must(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('hollow', 'provider:none', 'x'), ('mine', 'lock:name', '1')`,
		`INSERT INTO image (item_id, kind, path, tag) VALUES ('hollow', 'Primary', '/h.jpg', 'h'), ('full', 'Primary', '/f.jpg', 'f'), ('hollow', 'Backdrop', '/b.jpg', 'b')`,
		`INSERT INTO user_data (item_id, is_favorite, updated_at) VALUES ('hollow', 1, 'x')`,
		`INSERT INTO link (parent_id, child_id, position) VALUES ('c', 'hollow', 0)`)

	if n, err := s.CountDoubledSeasons(); n != 2 || err != nil {
		t.Errorf("%d to fold (%v), want 2", n, err)
	}
	if n, err := s.FoldSeasons(); n != 2 || err != nil {
		t.Fatalf("folded %d (%v), want 2", n, err)
	}
	if number(t, s, `SELECT count(*) FROM item WHERE id IN ('hollow', 'some')`) != 0 || inSeason(t, s, "full") != 3 || inSeason(t, s, "rest") != 5 {
		t.Error("the season is not one row holding every episode")
	}
	if number(t, s, `SELECT count(*) FROM item WHERE id = 'full' AND path = ?`, now) != 1 {
		t.Error("it did not take the folder that is there")
	}
	for what, q := range map[string]string{
		"its own poster":            `SELECT count(*) FROM image WHERE item_id = 'full' AND kind = 'Primary' AND path = '/f.jpg'`,
		"the picture it had not":    `SELECT count(*) FROM image WHERE item_id = 'full' AND kind = 'Backdrop'`,
		"the star":                  `SELECT count(*) FROM user_data WHERE item_id = 'full' AND is_favorite = 1`,
		"its place in a collection": `SELECT count(*) FROM link WHERE parent_id = 'c' AND child_id = 'full'`,
	} {
		if number(t, s, q) != 1 {
			t.Errorf("the season lost %s", what)
		}
	}
	if number(t, s, `SELECT count(*) FROM item_value WHERE item_id = 'full'`) != 0 {
		t.Error("it is marked as looked up and not found, which was the other row")
	}
	if inSeason(t, s, "colour") != 2 || inSeason(t, s, "grey") != 2 || inSeason(t, s, "mine") != 1 || inSeason(t, s, "other") != 1 {
		t.Error("two seasons that only share a number were joined")
	}
	if n, err := s.FoldSeasons(); n != 0 || err != nil {
		t.Errorf("a second run folded %d (%v)", n, err)
	}
}

// regression: "Season 1 - 1st GIG" was season 11, "Season 4 2nd-cour" was season 42, and
// nothing was ever found for them.
func TestRegressionASeasonHasItsFoldersNumber(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1)`)
	aSeason(t, s, "gig", "show", "Season 11", "/x/Season 1 - 1st GIG", 1, "/x/Season 1 - 1st GIG", 1, 2)
	aSeason(t, s, "four", "show", "Season 4", "/x/Season 4", 4, "/x/Season 4", 1, 2, 3)
	aSeason(t, s, "cour", "show", "Season 42", "/x/Season 4 2nd-cour", 4, "/x/Season 4 2nd-cour", 4, 5)
	aSeason(t, s, "named", "show", "Mine", "/x/Season 6 3rd", 6, "/x/Season 6 3rd", 1)
	aSeason(t, s, "real", "show", "Season 12", "/x/Season 12", 12, "/x/Season 12", 1)
	aSeason(t, s, "files", "show", "Season 5", "/x/Season 5", 3, "/x/Season 5", 1)            // the folder is the one that is right
	aSeason(t, s, "both", "show", "Season 78", "/x/Season 7 8th", 7, "/x/Season 7 8th", 1, 2) // not all of one season
	must(t, s, `UPDATE item SET index_number = 78 WHERE id = 'both'`, `UPDATE item SET parent_index_number = 8 WHERE id = 'both-c'`,
		`UPDATE item SET index_number = 11 WHERE id = 'gig'`, `UPDATE item SET index_number = 42 WHERE id = 'cour'`,
		`UPDATE item SET index_number = 63 WHERE id = 'named'`, `UPDATE item SET index_number = 5 WHERE id = 'files'`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('gig', 'provider:none', 'x'), ('gig', 'season:anilist', 'none'), ('named', 'lock:name', '1')`)
	if n, err := s.CountMisnumberedSeasons(); n != 3 || err != nil {
		t.Errorf("%d are wrong (%v), want 3", n, err)
	}
	if n, err := s.RenumberSeasons(); n != 3 || err != nil {
		t.Fatalf("%d put right (%v), want 3", n, err)
	}
	for id, want := range map[string]string{"gig": "Season 1", "cour": "Season 4", "named": "Mine", "real": "Season 12", "files": "Season 5", "both": "Season 78"} {
		if got := s.ItemName(id); got != want {
			t.Errorf("%s is called %s, want %s", id, got, want)
		}
	}
	if number(t, s, `SELECT index_number FROM item WHERE id = 'gig'`) != 1 || number(t, s, `SELECT count(*) FROM item_value WHERE item_id = 'gig'`) != 0 {
		t.Error("it is not looked up again under its own number")
	}
	// And the two halves of season 4 are one.
	if n, err := s.FoldSeasons(); n != 1 || err != nil || inSeason(t, s, "four") != 5 {
		t.Errorf("folded %d (%v), and season 4 holds %d", n, err, inSeason(t, s, "four"))
	}
}
