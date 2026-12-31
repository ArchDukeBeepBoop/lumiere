package store

import (
	"encoding/json"
	"fmt"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
)

// mixed is the two-room library with a collection in each room, both holding titles of both:
// what is left of a library made private after its films were put in collections.
func mixed(t *testing.T) (*Store, LibraryRooms) {
	s := twoRoomLibrary(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder, library_id, premiere_date) VALUES
			('open2', 'Movie', 'Open Film II', 0, 'fOpen', '2005-01-01'), ('room2', 'Movie', 'Room Film II', 0, 'fRoom', '2003-01-01'),
			('c', 'BoxSet', 'A Collection', 1, NULL, NULL), ('pc', 'BoxSet', 'A Kept Collection', 1, 'fRoom', NULL)`,
		`UPDATE item SET premiere_date = '2001-01-01' WHERE id IN ('open', 'room')`)
	s.AddLinks("c", []string{"open", "room2", "open2"})
	s.AddLinks("pc", []string{"room", "open2", "room2"})
	rooms, err := s.LibraryRooms()
	if err != nil {
		t.Fatal(err)
	}
	return s, rooms
}

// regression: what comes next after a film could be a private title, or name a private
// collection it is also in.
func TestRegressionWhatComesNextIsOfTheSameRoom(t *testing.T) {
	s, _ := mixed(t)
	for id, want := range map[string]string{"open": "open2 A Collection", "open2": " ", "room": "room2 A Kept Collection", "room2": " "} {
		next, in, _, err := s.NextInCollection(id)
		if got := next + " " + in; got != want || err != nil {
			t.Errorf("after %s: %q (%v), want %q", id, got, err, want)
		}
	}
	// Only in a private collection: nothing is next out here, and it is not named.
	must(t, s, `DELETE FROM link WHERE parent_id = 'c'`)
	s.AddLinks("pc", []string{"open"})
	if next, in, _, _ := s.NextInCollection("open"); next+in != "" {
		t.Errorf("%q in %q", next, in)
	}
}

// regression: one shared film was enough for a list of favourites to be taken for the film
// series' own collection, and filled with the rest of it.
func TestRegressionOnlyACollectionHoldingMostOfASeriesIsItsOwn(t *testing.T) {
	s, rooms := mixed(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('open3', 'Movie', 'Open Film III', 0, 'fOpen'), ('fav', 'BoxSet', 'Favourites', 1, NULL)`)
	s.AddLinks("fav", []string{"open3"})
	holding := func(private bool, films ...string) string {
		t.Helper()
		id, err := s.CollectionHolding(films, private, rooms)
		if err != nil {
			t.Fatal(err)
		}
		return id
	}
	if got := holding(false, "open", "open2", "open3"); got != "c" {
		t.Errorf("two of three are in c, and %q was taken", got)
	}
	if got := holding(false, "open", "open3", "x"); got != "" {
		t.Errorf("%q holds one of three", got)
	}
	if got := holding(true, "open", "open2"); got != "" {
		t.Errorf("half of them in the other room's %q", got)
	}
	if got := holding(true, "room", "room2"); got != "pc" {
		t.Errorf("the room's own is pc, and %q was taken", got)
	}
	must(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('c', 'tmdb_collection', '5'), ('pc', 'tmdb_collection', '5')`)
	for private, want := range map[bool]string{false: "c", true: "pc"} {
		if got, err := s.SeriesCollectionFor("5", private, rooms); got != want || err != nil {
			t.Errorf("private %v: the series' collection is %q (%v), want %q", private, got, err, want)
		}
	}
	// regression: a look-up that failed was "none", and a second collection was made.
	s.Close()
	if _, err := s.CollectionHolding([]string{"open"}, false, rooms); err == nil {
		t.Error("an unreadable library holds nothing")
	}
	if _, err := s.SeriesCollectionFor("5", false, rooms); err == nil {
		t.Error("an unreadable library has no collection for it")
	}
	if _, _, _, err := s.NextInCollection("open"); err == nil {
		t.Error("an unreadable library has nothing next")
	}
}

// regression: a private file or collection was named beside a copy of it outside the room.
func TestRegressionCopiesAndCollectionsAreComparedInOneRoom(t *testing.T) {
	s, _ := mixed(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder, library_id, size, runtime_ticks, path) VALUES
		('v1', 'Video', 'clip', 0, 'fOpen', 5000000000, 90, '/m/a/clip.mkv'), ('v2', 'Video', 'kept clip', 0, 'fRoom', 5000000000, 90, '/k/a/kept.mkv')`,
		`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('c2', 'BoxSet', 'A Kept', 1, NULL)`)
	copies, err := oneKind(s, "DuplicateCopies")
	if err != nil || copies.Count != 0 {
		t.Errorf("copies across the rooms: %+v (%v)", copies, err)
	}
	repeated, err := oneKind(s, "DuplicateCollections")
	if err != nil || repeated.Count != 0 {
		t.Errorf("collections across the rooms: %+v (%v)", repeated, err)
	}
	must(t, s, `UPDATE item SET library_id = 'fRoom' WHERE id IN ('v1', 'c2')`)
	copies, _ = oneKind(s, "DuplicateCopies")
	repeated, _ = oneKind(s, "DuplicateCollections")
	if copies.Count != 1 || repeated.Count != 1 {
		t.Errorf("in one room: %d copies and %d collections, want one of each", copies.Count, repeated.Count)
	}
}

// regression: past the twelve that are listed, a film with three copies counted twice.
func TestRegressionAFilmWithManyCopiesCountsOnce(t *testing.T) {
	s := testStore(t)
	for film := range healthSamples + 3 {
		for copy := range 3 {
			must(t, s, fmt.Sprintf(`INSERT INTO item (id, type, name, sort_name, production_year, is_folder, path) VALUES ('f%d-%d', 'Movie', 'Film %02d', 'Film %02d', 2001, 0, '/m/%d/%d/film.mkv')`,
				film, copy, film, film, film, copy))
		}
	}
	issue, err := oneKind(s, "DuplicateFilms")
	if err != nil || issue.Count != healthSamples+3 || len(issue.Samples) != healthSamples+3 {
		t.Errorf("%d films, %d listed (%v), want all %d", issue.Count, len(issue.Samples), err, healthSamples+3)
	}
	if i := ask(t, s, "DuplicateFilms", nil); i.Count != healthSamples+3 {
		t.Errorf("%d films in the whole report, want %d", i.Count, healthSamples+3)
	}
}

// regression: a private collection without a parent was filed with the main room's, and one
// put back from a backup of the collections came back outside the room.
func TestRegressionAPrivateCollectionStaysInItsRoom(t *testing.T) {
	s, _ := mixed(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('home', 'CollectionFolder', 'Collections', 1)`,
		`UPDATE item SET parent_id = 'home', library_id = 'fSets' WHERE id = 'c'`,
		`INSERT INTO item (id, type, name, is_folder) VALUES ('stray set', 'BoxSet', 'Stray', 1)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('pc', 'room:private', '1')`)
	if n, err := s.HomeStrayCollections(); n != 1 || err != nil {
		t.Errorf("filed %d (%v), want the stray one", n, err)
	}
	if got := s.ItemLibrary("pc"); got != "fRoom" {
		t.Errorf("the private one is now in %q", got)
	}
	path, err := s.WriteCollectionsExport(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	must(t, s, `DELETE FROM item WHERE type = 'BoxSet'`)
	if made, _, err := s.ImportCollections(path); err != nil || made < 2 {
		t.Fatalf("put back %d (%v)", made, err)
	}
	where := func(name string) string {
		id, _ := s.first(`SELECT id FROM item WHERE type = 'BoxSet' AND name = ?`, name)
		if id == "" {
			return "nowhere"
		}
		members, _ := s.linkedMembers(id)
		slices.Sort(members)
		return s.ItemLibrary(id) + " " + strings.Join(members, ",")
	}
	if got := where("A Kept Collection"); got != "fRoom room,room2" {
		t.Errorf("the private one came back in %s", got)
	}
	if got := where("A Collection"); strings.HasPrefix(got, "fRoom") || !strings.HasSuffix(got, " open,open2") {
		t.Errorf("the open one came back in %s", got)
	}
	// With none of its titles here, nothing says which library is its own.
	data, _ := os.ReadFile(path)
	var file struct{ Collections []ExportedCollection }
	json.Unmarshal(data, &file)
	for i := range file.Collections {
		file.Collections[i].Members = nil
		file.Collections[i].Name += " again"
	}
	data, _ = json.Marshal(file)
	path = filepath.Join(t.TempDir(), "again.json")
	os.WriteFile(path, data, 0o600)
	s.ImportCollections(path)
	if got := where("A Kept Collection again"); got != "nowhere" {
		t.Errorf("put back in %s", got)
	}
}

// regression: a show's number was read as a film's, so a film missing from a series with that
// number was never said to be.
func TestRegressionAShowsNumberIsNotAFilms(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('m', 'Movie', 'Film', 0), ('t', 'Series', 'Show', 1)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('m', 'provider:Tmdb', '10'), ('t', 'provider:Tmdb', '20')`)
	held, err := s.TmdbIDsHeld()
	if err != nil || !held["10"] || held["20"] {
		t.Errorf("held %v (%v)", held, err)
	}
}

// regression: with "any of these", a rule naming a library let the others reach the private ones.
func TestRegressionAMainRoomSmartCollectionHoldsNothingPrivate(t *testing.T) {
	s, rooms := mixed(t)
	any := SmartRules{Match: "any", Rules: []SmartRule{{Field: "library", Op: "is", Value: "vOpen"}, {Field: "name", Op: "contains", Value: "Film"}}}
	outside, err := s.SmartMembers(any, &rooms)
	if err != nil {
		t.Fatal(err)
	}
	slices.Sort(outside)
	if got := strings.Join(outside, " "); got != "loose open open2" {
		t.Errorf("the main room's holds %s", got)
	}
}

// regression: settings that could not be read were the defaults, and those were then saved.
func TestRegressionSettingsThatCannotBeReadAreNotTheDefaults(t *testing.T) {
	s := testStore(t)
	mine := DefaultServerSettings()
	mine.WatchedPercent, mine.AutoCollections = 77, false
	if _, err := s.SetSettings(mine); err != nil {
		t.Fatal(err)
	}
	if got := s.Settings(); got.WatchedPercent != 77 {
		t.Fatalf("%+v", got)
	}
	must(t, s, `ALTER TABLE meta RENAME TO meta_away`)
	if _, err := s.ReadSettings(); err == nil {
		t.Error("read, with nothing there to read")
	}
	if got := s.Settings(); got.WatchedPercent != 77 || got.AutoCollections {
		t.Errorf("went by %+v", got)
	}
	// Before any were read: nothing is done that may have been turned off.
	fresh := &Store{DB: s.DB}
	if got := fresh.Settings(); got.AutoCollections || got.ArtistPhotos {
		t.Errorf("a server that has read none does %+v", got)
	}
}

// regression: a picture whose record could not be read had no source, so it was replaced.
func TestRegressionAPictureThatCannotBeReadIsNotReplaced(t *testing.T) {
	s := testStore(t)
	if got := s.PictureSource("x", "Primary"); got != "" {
		t.Errorf("a title with none has %q", got)
	}
	s.Close()
	if got := s.PictureSource("x", "Primary"); !HandPicked(got) {
		t.Errorf("unreadable is %q, which gives way", got)
	}
}
