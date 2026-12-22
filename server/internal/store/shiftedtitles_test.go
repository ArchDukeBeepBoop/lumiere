package store

import "testing"

// The shape of the bug: a season whose TMDB titles came from a later season.
func TestCorrectProviderTitles(t *testing.T) {
	s := testStore(t)
	ep := func(id, name, file, overview string) {
		s.DB.Exec(`INSERT INTO item (id, type, name, path, series_id, overview, is_folder)
			VALUES (?, 'Episode', ?, ?, 'show', ?, 0)`, id, name, "/A/Paper Tower/Season 2/"+file, overview)
	}
	ep("right", "Apprentice Priestess", "Paper Tower - 2x01 - Apprentice Priestess.mkv", "Right synopsis.")
	ep("shifted", "Noble at Last", "Paper Tower - 2x02 - Blue Robes and Uncommon Sense.mkv", "Wrong synopsis.")
	ep("later", "Noble at Last", "Paper Tower - 4x01 - Noble at Last.mkv", "Right too.")
	ep("generic", "Episode 3", "Paper Tower - 2x03 - Needs.mkv", "Kept synopsis.")
	ep("locked", "Noble at Last", "Paper Tower - 2x04 - Orphanage Reforms.mkv", "Typed.")
	s.SetItemValue("locked", "lock:*", "1")
	s.DB.Exec(`INSERT INTO image (item_id, kind, path, tag) VALUES ('shifted', 'Primary', '/x/images/metadata/a.jpg', 't')`)

	shifted, generic, err := s.CorrectProviderTitles()
	if err != nil || shifted != 1 || generic != 1 {
		t.Fatalf("shifted %d generic %d (%v), want 1 and 1", shifted, generic, err)
	}
	check := func(id, wantName string, wantOverview bool) {
		var name string
		var overview *string
		s.DB.QueryRow(`SELECT name, overview FROM item WHERE id = ?`, id).Scan(&name, &overview)
		if name != wantName || (overview != nil) != wantOverview {
			t.Errorf("%s: name %q overview %v", id, name, overview)
		}
	}
	check("right", "Apprentice Priestess", true)
	check("shifted", "Blue Robes and Uncommon Sense", false)
	check("later", "Noble at Last", true)
	check("generic", "Needs", true)
	check("locked", "Noble at Last", true)
	// Kept on screen, marked for a frame of the file to replace.
	var stills, marked int
	s.DB.QueryRow(`SELECT count(*) FROM image WHERE item_id = 'shifted'`).Scan(&stills)
	s.DB.QueryRow(`SELECT count(*) FROM item_value WHERE item_id = 'shifted' AND kind = 'still:other-episode'`).Scan(&marked)
	if stills != 1 || marked != 1 {
		t.Errorf("stills %d marked %d, want 1 and 1", stills, marked)
	}
	// Reversible, as the other file-title fix is.
	if n, _ := s.UndoFileTitles(); n != 2 {
		t.Errorf("undo restored %d, want 2", n)
	}
}
