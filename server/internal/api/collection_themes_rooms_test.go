package api

import (
	"context"
	"io"
	"log/slog"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

func twoRoomStore(t *testing.T) (*store.Store, CollectionSuggestHandler) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	for _, l := range [][2]string{{"vMain", "fMain"}, {"vPriv", "fPriv"}} {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES (?, 'CollectionFolder', ?, 1)`, l[0], l[0])
		s.DB.Exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?)`, l[0], l[1])
	}
	s.SetMeta(metaPrivateLibraries, "vPriv")
	return s, CollectionSuggestHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
}

func show(s *store.Store, id, name, lib string) {
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Series', ?, 0, ?)`, id, name, lib)
}

// regression: one theme list served both rooms, so a theme made for the
// private room appeared in the main room's settings and switching one off
// switched it off in both (2026-12-20).
func TestRegressionEachRoomKeepsItsOwnThemes(t *testing.T) {
	s, h := twoRoomStore(t)
	for _, id := range []string{"a", "b", "c"} {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Movie', ?, 0, 'fMain')`, id, id)
		s.AddTags(id, []string{"time loop"})
	}
	for _, id := range []string{"p1", "p2", "p3"} {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Series', ?, 0, 'fPriv')`, id, id)
		s.AddTags(id, []string{"time loop"})
	}
	// Off in the private room only, and a theme of the room's own.
	private, _ := s.ThemesFor(true)
	for i := range private {
		if private[i].Slug == "time-loops" {
			private[i].Enabled = false
		}
	}
	private = append(private, store.Theme{Slug: "custom-pilots", Name: "Pilots", Keywords: []string{"pilot"}, Enabled: true, Custom: true, MatchNames: true})
	s.SaveThemesFor(true, private)

	h.ThemeCollections(context.Background(), 0)
	rooms := s.LibraryRooms([]string{"vPriv"})
	if s.ThemeCollectionFor("time-loops", false, rooms) == "" {
		t.Fatal("switching a theme off in the private room took it from the main room")
	}
	if s.ThemeCollectionFor("time-loops", true, rooms) != "" {
		t.Fatal("the private room's switch was ignored")
	}
	for _, theme := range s.Themes() {
		if theme.Slug == "custom-pilots" {
			t.Fatal("the private room's theme is in the main room's list")
		}
	}
	// Over HTTP: each room's list by its own address.
	rec := httptest.NewRecorder()
	h.Themes(rec, httptest.NewRequest("GET", "/Lumiere/Collections/Themes?private=1", nil))
	if !strings.Contains(rec.Body.String(), "custom-pilots") {
		t.Fatalf("private list: %s", rec.Body.String())
	}
	rec = httptest.NewRecorder()
	h.Themes(rec, httptest.NewRequest("GET", "/Lumiere/Collections/Themes", nil))
	if strings.Contains(rec.Body.String(), "custom-pilots") {
		t.Fatal("the main room's list shows the private room's theme")
	}
}

// Until the private room saves its own list, it reads the shared one it used
// to follow: an upgrade changes no one's collections.
func TestThePrivateRoomStartsFromTheSharedList(t *testing.T) {
	s, _ := twoRoomStore(t)
	main := s.Themes()
	main = append(main, store.Theme{Slug: "custom-x", Name: "X", Keywords: []string{"x"}, Enabled: true, Custom: true})
	s.SaveThemes(main)
	private, ok := s.ThemesFor(true)
	found := false
	for _, th := range private {
		found = found || th.Slug == "custom-x"
	}
	if !ok || !found {
		t.Fatal("the private room lost the themes it had before the split")
	}
}

func TestAThemeMatchesNamesAsWholeWordsWhenAsked(t *testing.T) {
	s, h := twoRoomStore(t)
	show(s, "n1", "Night Pilot", "fPriv")
	show(s, "n2", "The Pilots' Ward", "fPriv")
	show(s, "n3", "PILOT-chan!", "fPriv")
	show(s, "x1", "Pilotry Rhymes", "fPriv") // a longer word, not the keyword
	show(s, "m1", "Pilot Jackie", "fMain")   // the other room
	private, _ := s.ThemesFor(true)
	private = append(private, store.Theme{Slug: "custom-pilots", Name: "Pilots", Keywords: []string{"pilot"}, Enabled: true, Custom: true, MatchNames: true})
	s.SaveThemesFor(true, private)
	h.ThemeCollections(context.Background(), 0)

	rooms := s.LibraryRooms([]string{"vPriv"})
	id := s.ThemeCollectionFor("custom-pilots", true, rooms)
	if id == "" {
		t.Fatal("no collection from names")
	}
	got := map[string]bool{}
	rows, _ := s.DB.Query(`SELECT child_id FROM link WHERE parent_id = ?`, id)
	for rows.Next() {
		var c string
		rows.Scan(&c)
		got[c] = true
	}
	rows.Close()
	if !got["n1"] || !got["n2"] || !got["n3"] || got["x1"] || got["m1"] || len(got) != 3 {
		t.Fatalf("members %v", got)
	}

	// Without MatchNames, names find nothing.
	for i := range private {
		if private[i].Slug == "custom-pilots" {
			private[i].MatchNames = false
		}
	}
	s.SaveThemesFor(true, private)
	h.ThemeCollections(context.Background(), 0)
	if s.ThemeCollectionFor("custom-pilots", true, rooms) != "" {
		t.Fatal("names matched with MatchNames off")
	}
}

// A theme taken out of a room's list takes its collection with it — in that
// room only.
func TestARemovedThemeTakesItsCollectionInItsRoomOnly(t *testing.T) {
	s, h := twoRoomStore(t)
	for _, r := range [][2]string{{"fMain", "m"}, {"fPriv", "p"}} {
		for _, n := range []string{"1", "2", "3"} {
			show(s, r[1]+n, "Space Pirate "+n, r[0])
		}
	}
	theme := store.Theme{Slug: "custom-pirates", Name: "Pirates", Keywords: []string{"pirate"}, Enabled: true, Custom: true, MatchNames: true}
	for _, private := range []bool{false, true} {
		list, _ := s.ThemesFor(private)
		s.SaveThemesFor(private, append(list, theme))
	}
	h.ThemeCollections(context.Background(), 0)
	rooms := s.LibraryRooms([]string{"vPriv"})
	if s.ThemeCollectionFor("custom-pirates", false, rooms) == "" || s.ThemeCollectionFor("custom-pirates", true, rooms) == "" {
		t.Fatal("not built in both rooms")
	}
	list, _ := s.ThemesFor(true)
	var kept []store.Theme
	for _, th := range list {
		if th.Slug != "custom-pirates" {
			kept = append(kept, th)
		}
	}
	s.SaveThemesFor(true, kept)
	h.ThemeCollections(context.Background(), 0)
	if s.ThemeCollectionFor("custom-pirates", true, rooms) != "" {
		t.Fatal("removed from the private room, still there")
	}
	if s.ThemeCollectionFor("custom-pirates", false, rooms) == "" {
		t.Fatal("removing it in the private room took the main room's")
	}
}

// No answer is not "no themes": an unreadable list is refused, never served
// as the defaults the app would then save back over it.
func TestAnUnreadableThemeListIsRefusedNotDefaulted(t *testing.T) {
	s, h := twoRoomStore(t)
	s.SetMeta("theme_collections", "{not json")
	if _, ok := s.ThemesFor(false); ok {
		t.Fatal("a broken list read as fine")
	}
	rec := httptest.NewRecorder()
	h.Themes(rec, httptest.NewRequest("GET", "/Lumiere/Collections/Themes", nil))
	if rec.Code == 200 {
		t.Fatal("served defaults for an unreadable list")
	}
}

// regression: an unreadable list read as every built-in theme switched on,
// and a pass would have rebuilt the ones the owner had turned off.
func TestRegressionAnUnreadableListBuildsNothing(t *testing.T) {
	s, h := twoRoomStore(t)
	for _, id := range []string{"a", "b", "c"} {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Movie', ?, 0, 'fMain')`, id, id)
		s.AddTags(id, []string{"time loop"})
	}
	s.SetMeta("theme_collections", "{not json")
	if made, _ := h.ThemeCollections(context.Background(), 0); made != 0 {
		t.Fatalf("built %d collections from a list it could not read", made)
	}
}
