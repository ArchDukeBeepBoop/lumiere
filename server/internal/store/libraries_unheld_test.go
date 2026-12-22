package store

import "testing"

// regression: a folder taken out of its library left its 243 rows behind
// under the old folder id, in the database and out of every app.
func TestRegressionAFolderNoLibraryHoldsIsForgotten(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('v', 'held')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, path) VALUES ('keep', 'Movie', 'Kept', 0, 'held', '/h/1')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, path) VALUES ('gone', 'Movie', 'Gone', 0, 'old', '/o/1')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, path) VALUES ('seen', 'Movie', 'Seen', 0, 'old', '/o/2')`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('gone', 'genre', 'Drama')`,
		`INSERT INTO user_data (item_id, played, updated_at) VALUES ('seen', 1, '2026-01-01')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	forgotten, handed, err := s.ForgetUnheldLibraries()
	if err != nil || forgotten != 1 || handed != 1 {
		t.Fatalf("forgotten %d handed %d err %v", forgotten, handed, err)
	}
	var n int
	s.DB.QueryRow(`SELECT COUNT(*) FROM item WHERE id = 'keep'`).Scan(&n)
	if n != 1 {
		t.Fatal("a held library's row went")
	}
	s.DB.QueryRow(`SELECT COUNT(*) FROM item_value WHERE item_id = 'gone'`).Scan(&n)
	if n != 0 {
		t.Fatal("the forgotten row's values stayed")
	}
	var lib *string
	s.DB.QueryRow(`SELECT library_id FROM item WHERE id = 'seen'`).Scan(&lib)
	if lib != nil {
		t.Fatal("a watched row must be handed to the orphan pass, not deleted")
	}
}

// No library folder read means nothing is touched.
func TestNoLibrariesReadMeansNothingIsForgotten(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id, path) VALUES ('x', 'Movie', 'X', 0, 'old', '/o/1')`)
	if forgotten, _, _ := s.ForgetUnheldLibraries(); forgotten != 0 {
		t.Fatal("forgot rows with no libraries known")
	}
}

// regression: history was checked row by row, so a show whose episode had been
// watched was deleted from around that episode.
func TestRegressionAShowIsKeptWithItsWatchedEpisode(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('v', 'held')`,
		`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('show', 'Series', 'Show', 1, 'old')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, series_id) VALUES ('season', 'Season', 'S1', 1, 'old', 'show')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, series_id, season_id) VALUES ('ep', 'Episode', 'E1', 0, 'old', 'show', 'season')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, series_id, season_id) VALUES ('ep2', 'Episode', 'E2', 0, 'old', 'show', 'season')`,
		`INSERT INTO user_data (item_id, played, updated_at) VALUES ('ep', 1, '2026-01-01')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if _, _, err := s.ForgetUnheldLibraries(); err != nil {
		t.Fatal(err)
	}
	var kept int
	s.DB.QueryRow(`SELECT COUNT(*) FROM item WHERE id IN ('show', 'season', 'ep')`).Scan(&kept)
	if kept != 3 {
		t.Fatalf("kept %d of the show, its season and the watched episode", kept)
	}
}
