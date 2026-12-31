package store

import (
	"math/rand/v2"
	"testing"
)

func failed[T any](_ T, err error) error { return err }

// regression: a music library whose folders could not be read was a shelf with nothing on it.
func TestRegressionAnUnreadableLibraryIsNotAnEmptyShelf(t *testing.T) {
	s := testStore(t)
	must(t, s, `DROP TABLE library_folder`)
	for what, err := range map[string]error{
		"top artists":  failed(s.TopArtists("v", 10)),
		"genre covers": failed(s.GenreCovers("v")),
		"a shelf":      failed(s.MusicShelf("v", "topsongs", "2026-12-28", 10)),
		"radio":        failed(s.MusicRadio("v", RadioSeed{Station: "you"}, nil, 10, rand.New(rand.NewPCG(1, 2)))),
	} {
		if err == nil {
			t.Errorf("%s: no error", what)
		}
	}
}

// regression: a collection that could not be filled was reported as filled, and every ten
// minutes each place in it was written again though none had changed.
func TestRegressionACollectionThatCouldNotBeFilledSaysSo(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('c', 'BoxSet', 'C', 1), ('a', 'Movie', 'A', 0), ('b', 'Movie', 'B', 0), ('d', 'Movie', 'D', 0)`)
	if added, gone, err := s.SyncLinks("c", []string{"a", "b"}); added != 2 || gone != 0 || err != nil {
		t.Fatalf("%d added, %d gone, %v", added, gone, err)
	}
	if err := s.OrderLinks("c", []string{"b", "a"}); err != nil {
		t.Fatal(err)
	}
	refuse(t, s, "UPDATE", "link", "1")
	if s.OrderLinks("c", []string{"b", "a"}) != nil {
		t.Error("an order that had not changed was written again")
	}
	if s.OrderLinks("c", []string{"a", "b"}) == nil {
		t.Error("an order that was not kept was reported as kept")
	}
	for verb, members := range map[string][]string{"INSERT": {"a", "b", "d"}, "DELETE": {"a"}} {
		must(t, s, `DROP TRIGGER refuse`)
		refuse(t, s, verb, "link", "1")
		if _, _, err := s.SyncLinks("c", members); err == nil {
			t.Errorf("%s refused, and nothing said", verb)
		}
	}
	must(t, s, `DROP TRIGGER refuse`)
	refuse(t, s, "INSERT", "item_value", "NEW.kind = 'tag'")
	if s.AddTags("a", []string{"sea"}) == nil {
		t.Error("tags that were not kept were reported as kept")
	}
}

// regression: a renamed or renumbered episode kept its old name in Next Up until something
// was watched.
func TestRegressionNextUpHasTheNewNameAtOnce(t *testing.T) {
	s := testStore(t)
	addEpisode(t, s, "e1", "show", 1, 1, true)
	addEpisode(t, s, "e2", "show", 1, 2, false)
	if up, err := s.NextUp("", 20); err != nil || len(up) != 1 || up[0].Name != "e2" {
		t.Fatalf("%v, %v", ids(up), err)
	}
	must(t, s, `UPDATE item SET name = 'The Real Name' WHERE id = 'e2'`)
	if up, _ := s.NextUp("", 20); len(up) != 1 || up[0].Name != "The Real Name" {
		t.Errorf("Next Up still says %q", up[0].Name)
	}
}
