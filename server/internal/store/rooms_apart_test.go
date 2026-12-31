package store

import (
	"slices"
	"strings"
	"testing"
)

// madeOf makes a collection with these marks, holding these titles.
func madeOf(t *testing.T, s *Store, kind, name, library string, members []string, marks ...string) string {
	t.Helper()
	id, err := s.CreateIn(kind, name, library, members)
	if err != nil {
		t.Fatal(err)
	}
	for i := 0; i+1 < len(marks); i += 2 {
		must(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('`+id+`', '`+marks[i]+`', '`+marks[i+1]+`')`)
	}
	return id
}

// holds is what a collection lists, and the room it is in.
func holds(t *testing.T, s *Store, id string) string {
	t.Helper()
	members, err := s.linkedMembers(id)
	if err != nil {
		t.Fatal(err)
	}
	slices.Sort(members)
	if number(t, s, `SELECT count(*) FROM item WHERE id = ?`, id) == 0 {
		return "gone"
	}
	room := "main"
	if s.IsPrivate(id) {
		room = "room"
	}
	if marked := number(t, s, `SELECT count(*) FROM item_value WHERE item_id = ? AND kind = 'room:private'`, id) > 0; marked != (room == "room") {
		room += ", marked otherwise"
	}
	return room + ": " + strings.Join(members, " ")
}

// regression: when a library was made private its titles stayed in the main room's film series
// and franchises for good, and in its other collections until the next night, whose names and
// made-up pictures say what they are.
func TestRegressionALibraryMadePrivateTakesItsCollectionsWithIt(t *testing.T) {
	s := twoRoomLibrary(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('room2', 'Movie', 'Room Film II', 0, 'fRoom')`)
	s.SetMeta(MetaPrivateLibraries, "")
	mixed, both := []string{"open", "room"}, []string{"room", "room2"}
	series := madeOf(t, s, "BoxSet", "Series", "", mixed, "auto:collection", "1", "tmdb_collection", "1", "art:mosaic", "1")
	picked := madeOf(t, s, "BoxSet", "Mine", "", mixed, "art:mosaic", "1")
	whole := madeOf(t, s, "BoxSet", "Room Film Collection", "", both, "auto:collection", "1", "tmdb_collection", "2")
	franchise := madeOf(t, s, "BoxSet", "Franchise", "", both, "anilist:franchise", "77:library")
	kept := madeOf(t, s, "BoxSet", "My evenings", "", []string{"room"})
	list := madeOf(t, s, "Playlist", "Later", "", both)
	theme := madeOf(t, s, "BoxSet", "Theme", "", both, "auto:collection", "1", "theme", "heist")
	must(t, s, `INSERT INTO user_data (item_id, is_favorite, updated_at) VALUES ('`+theme+`', 1, 'x')`)

	if redraw, err := s.KeepRoomsApart(); len(redraw) != 0 || err != nil {
		t.Errorf("nothing is private: %v %v", redraw, err)
	}
	// The room has this theme's collection already.
	s.SetMeta(MetaPrivateLibraries, "vRoom")
	own := madeOf(t, s, "BoxSet", "Theme", "fRoom", []string{"room2"}, "auto:collection", "1", "theme", "heist")
	redraw, err := s.KeepRoomsApart()
	if err != nil {
		t.Fatal(err)
	}
	want := map[string]string{series: "main: open", picked: "main: open room", whole: "room: room room2", franchise: "room: room room2",
		kept: "room: room", list: "room: room room2", theme: "gone", own: "room: room room2"}
	for id, w := range want {
		if got := holds(t, s, id); got != w {
			t.Errorf("%s: %q, want %q", s.ItemName(id), got, w)
		}
	}
	slices.Sort(redraw)
	if drawn := []string{series, picked}; !slices.Equal(redraw, slices.Sorted(slices.Values(drawn))) {
		t.Errorf("to be drawn again: %v, want %v", redraw, drawn)
	}
	if number(t, s, `SELECT count(*) FROM item_value WHERE item_id = ? AND value = '77:room'`, franchise) != 1 {
		t.Error("the overnight pass would not find the franchise, and make another")
	}
	if number(t, s, `SELECT count(*) FROM user_data WHERE item_id = ? AND is_favorite = 1`, own) != 1 {
		t.Error("the star did not follow the theme")
	}

	// Private no longer: they come back, except the mixed one that gave its title up.
	s.SetMeta(MetaPrivateLibraries, "")
	if _, err := s.KeepRoomsApart(); err != nil {
		t.Fatal(err)
	}
	for id, w := range map[string]string{whole: "main: room room2", franchise: "main: room room2", kept: "main: room", list: "main: room room2", own: "main: room room2"} {
		if got := holds(t, s, id); got != w {
			t.Errorf("back, %s: %q, want %q", s.ItemName(id), got, w)
		}
	}
	if number(t, s, `SELECT count(*) FROM item_value WHERE item_id = ? AND value = '77:library'`, franchise) != 1 {
		t.Error("the franchise is still marked as the room's")
	}
}

// A second library stays private: what was filed in the first moves there, not outside.
func TestACollectionStaysInTheRoomWhileOneOfItsTitlesDoes(t *testing.T) {
	s := twoRoomLibrary(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('vOther', 'CollectionFolder', 'Other', 1)`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('vOther', 'fOther')`,
		`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('other', 'Movie', 'Other Film', 0, 'fOther')`)
	s.SetMeta(MetaPrivateLibraries, "vRoom,vOther")
	id := madeOf(t, s, "BoxSet", "Both", "fRoom", []string{"room", "other"})
	s.SetMeta(MetaPrivateLibraries, "vOther")
	if _, err := s.KeepRoomsApart(); err != nil {
		t.Fatal(err)
	}
	if got, folder := holds(t, s, id), s.ItemLibrary(id); got != "room: other room" || folder != "fOther" {
		t.Errorf("%q in %q", got, folder)
	}
}

// regression: the picture made for a main room's collection showed the private titles in it.
func TestRegressionACollectionsPictureShowsItsOwnRoom(t *testing.T) {
	s, _ := mixed(t)
	for _, id := range []string{"open", "open2", "room", "room2"} {
		s.SetImage(id, "Primary", "/"+id+".jpg", "t", 0)
	}
	if _, posters := s.CollectionPosters("c"); strings.Join(posters, " ") != "/open.jpg /open2.jpg" {
		t.Errorf("the main room's is made from %v", posters)
	}
	if _, posters := s.CollectionPosters("pc"); len(posters) != 3 {
		t.Errorf("the private room's is made from %v", posters)
	}
	must(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('c', 'art:mosaic', '1')`,
		`INSERT INTO image (item_id, kind, path, tag) VALUES ('c', 'Primary', '/c.jpg', 't'), ('pc', 'Primary', '/picked.jpg', 't')`)
	for _, id := range []string{"c", "pc"} {
		if err := s.DropMadePoster(id); err != nil {
			t.Fatal(err)
		}
	}
	if number(t, s, `SELECT count(*) FROM image WHERE item_id = 'c'`) != 0 || number(t, s, `SELECT count(*) FROM image WHERE item_id = 'pc'`) != 1 {
		t.Error("a made-up picture goes, and a picked one stays")
	}
	must(t, s, `ALTER TABLE library_folder RENAME TO away`)
	if ours, posters := s.CollectionPosters("c"); ours || posters != nil {
		t.Errorf("which room is which could not be read, and it would be made from %v", posters)
	}
}

// regression: a private collection with the same name stood for the main room's, so the main
// room never got its own, and the other way round.
func TestRegressionACollectionStandsForItsOwnRoomOnly(t *testing.T) {
	s := twoRoomLibrary(t)
	madeOf(t, s, "BoxSet", "Heist Collection", "fRoom", []string{"room", "open"})
	for private, want := range map[bool]bool{true: true, false: false} {
		if got := s.CoveredByCollection("Heist", []string{"stray"}, private); got != want {
			t.Errorf("by its name, private %v: %v", private, got)
		}
		if got := s.CoveredByCollection("Other", []string{"room", "open"}, private); got != want {
			t.Errorf("by its titles, private %v: %v", private, got)
		}
	}
	must(t, s, `ALTER TABLE library_folder RENAME TO away`)
	if !s.CoveredByCollection("Heist", []string{"stray"}, false) {
		t.Error("which room is which could not be read, and another would be made")
	}
}
