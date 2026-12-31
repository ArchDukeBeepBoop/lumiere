package store

import "testing"

// Regression: searching people inside the private room offered the rest of
// the library's actors, and outside it offered people credited only on
// private titles. The same for starred people on Favourites.
func TestRegressionPeopleFollowTheRoom(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		// A library and the folder its titles are in have different ids, as they always do.
		`INSERT INTO library_folder (view_id, folder_id) VALUES
			('11111111111111111111111111111111', 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'),
			('22222222222222222222222222222222', 'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb')`,
		`INSERT INTO item (id, type, name, library_id) VALUES
			('pub1', 'Movie', 'p1', 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'),
			('pub2', 'Movie', 'p2', 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa'),
			('priv', 'Movie', 'x', 'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb')`,
		`INSERT INTO person (item_id, person_id, name, role, type) VALUES
			('pub1', 'both', 'Ann Both', 'r', 'Actor'), ('pub2', 'both', 'Ann Both', 'r', 'Actor'),
			('priv', 'both', 'Ann Both', 'r', 'Actor'),
			('pub1', 'pub', 'Ann Public', 'r', 'Actor'),
			('priv', 'priv', 'Ann Private', 'r', 'Actor'),
			('gone', 'gone', 'Ann Gone', 'r', 'Actor')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	for _, id := range []string{"both", "pub", "priv", "gone"} {
		s.SetFavorite(id, true)
	}
	private := "22222222222222222222222222222222"
	ids := func(got []PersonMatch) map[string]int {
		out := map[string]int{}
		for _, p := range got {
			out[p.ID] = p.Credits
		}
		return out
	}
	outside := ParsePeopleScope("", private)
	inside := ParsePeopleScope(private, "")
	for name, list := range map[string]func(PeopleScope) ([]PersonMatch, error){
		"search":    func(sc PeopleScope) ([]PersonMatch, error) { return s.SearchPeople("ann", 10, sc) },
		"favorites": s.FavoritePeople,
	} {
		out, err := list(outside)
		if err != nil {
			t.Fatal(err)
		}
		if got := ids(out); len(got) != 2 || got["priv"] != 0 || got["both"] != 2 {
			t.Errorf("%s outside the room: %v, want both (2 titles) and pub, never priv", name, got)
		}
		in, err := list(inside)
		if err != nil {
			t.Fatal(err)
		}
		if got := ids(in); len(got) != 2 || got["pub"] != 0 || got["both"] != 1 {
			t.Errorf("%s inside the room: %v, want both (1 title) and priv, never pub", name, got)
		}
		all, _ := list(PeopleScope{})
		if len(all) != 3 {
			t.Errorf("%s unscoped: %d, want everyone", name, len(all))
		}
	}
	// An app that asks without saying which libraries are private is answered as if it had.
	s.SetMeta(MetaPrivateLibraries, private)
	if all, _ := s.SearchPeople("ann", 10, PeopleScope{}); len(all) != 2 || ids(all)["priv"] != 0 {
		t.Errorf("unscoped, with a private library: %v", ids(all))
	}
	if odd, _ := s.SearchPeople("a_n", 10, PeopleScope{}); len(odd) != 0 {
		t.Errorf("an underscore was read as any letter: %v", ids(odd))
	}
}
