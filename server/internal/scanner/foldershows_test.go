package scanner

import "testing"

// regression: "Favorites" was listed twice in a folder library, once as a
// folder and once as a show made from the one numbered file in it (2026-12-25).
func TestRegressionAFolderOfVideosIsNotAlsoAShow(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t,
		"Favorites/Another clip.mp4", "Favorites/Clip two.mp4", "Favorites/Kept S01E02.mp4", "Favorites/Zebra.mp4",
		"A Real Show/Season 1/A Real Show S01E01.mkv", "A Real Show/Season 1/A Real Show S01E02.mkv",
		"A Real Show/A stray.mkv")
	db := s.Store.DB
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := db.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	count := func(q string) (n int) {
		t.Helper()
		if err := db.QueryRow(q).Scan(&n); err != nil {
			t.Fatal(err)
		}
		return n
	}
	exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('view', 'CollectionFolder', 'Clips', 1)`)
	exec(`INSERT INTO item (id, type, name, path, is_folder) VALUES ('lib', 'Folder', 'Clips', ?, 1)`, root)
	exec(`INSERT INTO library_folder (view_id, folder_id) VALUES ('view', 'lib')`)
	exec(`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('show', 'Series', 'Favorites', 'lib', ?, 1)`, root+"/Favorites")
	exec(`INSERT INTO item (id, type, name, library_id, parent_id, series_id, is_folder) VALUES ('season', 'Season', 'Season 1', 'lib', 'show', 'show', 1)`)
	exec(`INSERT INTO item (id, type, name, library_id, parent_id, series_id, season_id, parent_index_number, index_number, path, size)
		VALUES ('clip', 'Episode', 'Episode 2', 'lib', 'season', 'show', 'season', 1, 2, ?, 5)`, root+"/Favorites/Kept S01E02.mp4")
	exec(`INSERT INTO user_data (item_id, played, updated_at) VALUES ('clip', 1, '2026-12-01')`)

	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	roots := []Root{{LibraryID: "lib", Path: root}}
	// Twice: the pass that files season extras used to make the show again.
	for pass := 1; pass <= 2; pass++ {
		if _, err := Repair(db, s.Log); err != nil {
			t.Fatal(err)
		}
		if _, err := RelinkSeasonExtras(db, roots, s.Log); err != nil {
			t.Fatal(err)
		}
		if n := count(`SELECT count(*) FROM item WHERE name = 'Favorites'`); n != 1 {
			t.Fatalf("pass %d: Favorites is listed %d times", pass, n)
		}
	}
	if n := count(`SELECT count(*) FROM item c JOIN item f ON f.id = c.parent_id JOIN user_data u ON u.item_id = c.id
		WHERE c.id = 'clip' AND c.type = 'Video' AND c.name = 'Kept S01E02' AND f.type = 'Folder' AND f.name = 'Favorites' AND u.played = 1`); n != 1 {
		t.Fatal("the clip lost its folder, its name or its watch state")
	}
	if n := count(`SELECT count(*) FROM item WHERE type = 'Episode'`); n != 2 {
		t.Fatalf("the real show has %d episodes, not 2", n)
	}
}

// regression: a numbered file added later must not bring the show back.
func TestRegressionANumberedFileAddedToAFolderOfVideosIsAVideo(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Favorites/A.mp4", "Favorites/B.mp4", "Favorites/Z S02E03.mp4")
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('view', 'CollectionFolder', 'Clips', 1)`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('view', 'lib')`,
	} {
		if _, err := s.Store.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	var shows int
	s.Store.DB.QueryRow(`SELECT count(*) FROM item WHERE type IN ('Series', 'Season', 'Episode')`).Scan(&shows)
	if shows != 0 {
		t.Fatalf("the scan made %d show rows", shows)
	}
}
