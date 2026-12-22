package store

import "testing"

// regression: a show re-created under a new id (its folder renamed) left its
// collection pointing at nothing — CollectionsWithGoneTitles grew in the trial.
func TestRegressionCollectionsFollowARenamedTitle(t *testing.T) {
	s := testStore(t)
	exec := func(q string, args ...any) {
		if _, err := s.DB.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES
		('box', 'BoxSet', 'Box', 1, 'boxes'),
		('old', 'Series', 'Show', 1, 'lib'),
		('twin', 'Series', 'Twin', 1, 'lib'), ('twin2', 'Series', 'Twin', 1, 'lib'), ('twin3', 'Series', 'Twin', 1, 'lib')`)
	exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('old', 'provider:Tmdb', '42')`)
	exec(`INSERT INTO link (parent_id, child_id, position) VALUES ('box', 'old', 0), ('box', 'twin', 1)`)
	// The rename: a new row with the same match, then the old one goes.
	exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('new', 'Series', 'Show (2024)', 1, 'lib')`)
	exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('new', 'provider:Tmdb', '42')`)
	exec(`DELETE FROM item_value WHERE item_id = 'old'`) // as removeFile does, before the row
	exec(`DELETE FROM item WHERE id = 'old'`)
	exec(`DELETE FROM item WHERE id = 'twin'`) // two candidates by name: ambiguous
	moved, err := HealCollectionMembers(s.DB)
	if err != nil {
		t.Fatal(err)
	}
	var members []string
	rows, _ := s.DB.Query(`SELECT child_id FROM link WHERE parent_id = 'box' ORDER BY position`)
	for rows.Next() {
		var id string
		rows.Scan(&id)
		members = append(members, id)
	}
	rows.Close()
	if len(members) != 2 || members[0] != "new" || members[1] != "twin" {
		t.Fatalf("members %v (moved %d): the renamed show follows; the ambiguous one is left for Health", members, moved)
	}
	if moved != 1 {
		t.Fatalf("moved %d, want 1: the match is noted even when it is deleted before the title", moved)
	}
}

// regression: healing never lowers a collection's member count. A gap whose
// successor is already a member is left for Library Health (the trial's
// collectionMembers fell 2300 to 2298 when it was deleted).
func TestRegressionHealingNeverDropsAMember(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('box', 'BoxSet', 'Box', 1, 'b'), ('old', 'Series', 'Show', 1, 'lib'), ('new', 'Series', 'Show', 1, 'lib')`)
	s.DB.Exec(`INSERT INTO link (parent_id, child_id, position) VALUES ('box', 'old', 0), ('box', 'new', 1)`)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('x', 'Series', 'X', 1, 'lib')`)
	s.DB.Exec(`DELETE FROM item WHERE id = 'old'`)
	moved, err := HealCollectionMembers(s.DB)
	var links int
	s.DB.QueryRow(`SELECT count(*) FROM link WHERE parent_id = 'box'`).Scan(&links)
	if err != nil || moved != 0 || links != 2 {
		t.Fatalf("moved %d, links %d (%v): an entry whose successor is already there stays", moved, links, err)
	}
}
