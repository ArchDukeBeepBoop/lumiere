package store

import "testing"

func TestSeasonsCalledLikeShow(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Herb Notes', 1)`)
	add := func(id, name string, index int) {
		s.DB.Exec(`INSERT INTO item (id, type, name, parent_id, index_number, is_folder) VALUES (?, 'Season', ?, 'show', ?, 1)`, id, name, index)
	}
	add("s3", "Herb Notes", 3)
	add("s2", "Season 2 - The Palace", 2)
	if n, err := s.RenameSeasonsCalledLikeShow(); err != nil || n != 1 {
		t.Fatalf("renamed %d (%v)", n, err)
	}
	var name string
	s.DB.QueryRow(`SELECT name FROM item WHERE id = 's3'`).Scan(&name)
	if name != "Season 3" {
		t.Fatalf("got %q", name)
	}
	s.DB.QueryRow(`SELECT name FROM item WHERE id = 's2'`).Scan(&name)
	if name != "Season 2 - The Palace" {
		t.Fatalf("a named season changed: %q", name)
	}
	// And identifying a season no longer renames it.
	if err := s.ApplyIdentification("s3", Identification{Name: "Herb Notes", ProviderIDs: map[string]string{"Tmdb": "1"}}); err != nil {
		t.Fatal(err)
	}
	s.DB.QueryRow(`SELECT name FROM item WHERE id = 's3'`).Scan(&name)
	if name != "Season 3" {
		t.Fatalf("identify renamed the season to %q", name)
	}
}
