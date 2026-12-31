package store

import (
	"reflect"
	"testing"
)

func TestRegressionATitlesCollectionsLeaveThemesOut(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, sort_name, is_folder) VALUES
			('world', 'BoxSet', 'Another World', 'Another World', 1),
			('aaa', 'BoxSet', 'Aaa Picks', 'Aaa Picks', 1),
			('fr', 'BoxSet', 'Tensei Kizoku', 'Tensei Kizoku', 1),
			('show', 'Series', 'Aristocrat', 'Aristocrat', 1)`,
		`INSERT INTO link (parent_id, child_id) VALUES ('world', 'show'), ('aaa', 'show'), ('fr', 'show')`,
		`INSERT INTO item_value (item_id, kind, value) VALUES
			('world', 'theme', 'isekai'), ('fr', 'anilist:franchise', '1:library')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	ids, err := s.CollectionsOf("show")
	if err != nil {
		t.Fatal(err)
	}
	// The franchise first, the theme not at all.
	if want := []string{"fr", "aaa"}; !reflect.DeepEqual(ids, want) {
		t.Fatalf("collections = %v, want %v", ids, want)
	}
	if ids, _ := s.CollectionsOf("nothing"); ids == nil || len(ids) != 0 {
		t.Fatalf("a title in no collection answers an empty list, got %v", ids)
	}
}

// The app reads these as one story told in parts: the rest of them on a show's page, in order.
// A smart collection is a list by rule, and the women creators' one hundred shows by many hands.
func TestRegressionATitlesCollectionsLeaveMadeListsOut(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, sort_name, is_folder) VALUES ('rules', 'BoxSet', 'A', 'A', 1),
			('women', 'BoxSet', 'B', 'B', 1), ('films', 'BoxSet', 'C', 'C', 1), ('own', 'BoxSet', 'D', 'D', 1), ('show', 'Series', 'S', 'S', 1)`,
		`INSERT INTO link (parent_id, child_id) VALUES ('rules', 'show'), ('women', 'show'), ('films', 'show'), ('own', 'show')`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('rules', 'smart:rules', '{}'), ('women', 'women_creators', '1'),
			('films', 'auto:collection', '1')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	ids, err := s.CollectionsOf("show")
	if err != nil {
		t.Fatal(err)
	}
	if want := []string{"films", "own"}; !reflect.DeepEqual(ids, want) {
		t.Fatalf("collections = %v, want %v", ids, want)
	}
}
