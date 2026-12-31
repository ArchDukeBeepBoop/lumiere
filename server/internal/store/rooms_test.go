package store

import (
	"slices"
	"testing"
)

// twoRoomLibrary is a main library and a private one, a folder no library owns any more,
// and a film in each, with one in no folder at all.
func twoRoomLibrary(t *testing.T) *Store {
	t.Helper()
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('vOpen', 'CollectionFolder', 'Films', 1), ('vRoom', 'CollectionFolder', 'Kept', 1)`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('vOpen', 'fOpen'), ('vRoom', 'fRoom')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, size) VALUES
			('open', 'Movie', 'Open Film', 0, 'fOpen', 10), ('room', 'Movie', 'Room Film', 0, 'fRoom', 90),
			('stray', 'Movie', 'Stray Film', 0, 'fGone', 50), ('loose', 'Movie', 'Loose Film', 0, NULL, 20)`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if err := s.SetMeta(MetaPrivateLibraries, "vRoom"); err != nil {
		t.Fatal(err)
	}
	return s
}

// The rule and its query agree about every kind of row.
func TestTheRoomRuleAndItsQueryAgree(t *testing.T) {
	s := twoRoomLibrary(t)
	for _, private := range []string{"vRoom", ""} {
		s.SetMeta(MetaPrivateLibraries, private)
		rooms, err := s.LibraryRooms()
		if err != nil {
			t.Fatal(err)
		}
		for _, wantPrivate := range []bool{false, true} {
			where, args := rooms.Clause("i.library_id", wantPrivate)
			rows, err := s.DB.Query(`SELECT i.id FROM item i WHERE i.type = 'Movie' AND `+where+` ORDER BY i.id`, args...)
			if err != nil {
				t.Fatal(err)
			}
			var byQuery, byRule []string
			for rows.Next() {
				var id string
				rows.Scan(&id)
				byQuery = append(byQuery, id)
			}
			rows.Close()
			for _, id := range []string{"loose", "open", "room", "stray"} {
				if rooms.In(s.ItemLibrary(id), wantPrivate) {
					byRule = append(byRule, id)
				}
			}
			if !slices.Equal(byQuery, byRule) {
				t.Errorf("private=%q room=%v: the query lists %v, the rule %v", private, wantPrivate, byQuery, byRule)
			}
			want := map[bool][]string{false: {"loose", "open"}, true: {"room", "stray"}}[wantPrivate]
			if private == "" {
				want = map[bool][]string{false: {"loose", "open", "room", "stray"}, true: nil}[wantPrivate]
			}
			if !slices.Equal(byRule, want) {
				t.Errorf("private=%q room=%v: listed %v, want %v", private, wantPrivate, byRule, want)
			}
		}
	}
}

// regression: a failed read of the private list read as "nothing is private", and a pass or a
// page went on with every private title in the main room.
func TestRegressionAnUnreadableListIsNotNothingPrivate(t *testing.T) {
	s := twoRoomLibrary(t)
	if s.IsPrivate("open") || !s.IsPrivate("room") || !s.IsPrivate("not here") {
		t.Fatal("whether a title is private is wrong before anything fails")
	}
	if _, err := s.DB.Exec(`ALTER TABLE meta RENAME TO meta_away`); err != nil {
		t.Fatal(err)
	}
	if _, err := s.LibraryRooms(); err == nil {
		t.Error("the private list could not be read, and nothing said so")
	}
	if !s.IsPrivate("open") {
		t.Error("not known must count as private")
	}
	if _, err := s.PrivateRoots(); err == nil {
		t.Error("the private folders could not be read, and the log was told there are none")
	}
	if _, err := s.PrivateLibraryNames(); err == nil {
		t.Error("the private libraries' names could not be read, and the log was told there are none")
	}
	if _, _, err := s.AniListLibraries(); err == nil {
		t.Error("the AniList choice could not be read, and read as the default")
	}
	for name, ask := range map[string]func() error{
		"overview":       func() error { _, err := s.LibraryOverview(false); return err },
		"subtitle queue": func() error { _, err := s.SubtitleQueueByShow(false); return err },
	} {
		if ask() == nil {
			t.Errorf("%s answered without knowing what is private", name)
		}
	}
}

// regression: Settings › About This Library named the five largest files of every library,
// private ones too, whichever room it was opened in (2026-12-27).
func TestRegressionTheOverviewIsOneRooms(t *testing.T) {
	s := twoRoomLibrary(t)
	s.DB.Exec(`INSERT INTO user_data (item_id, played, updated_at) VALUES ('open', 1, '2026-12-01'), ('room', 1, '2026-12-01')`)
	names := func(o Overview) (out []string) {
		for _, f := range o.Largest {
			out = append(out, f.Name)
		}
		return out
	}
	main, err := s.LibraryOverview(false)
	if err != nil {
		t.Fatal(err)
	}
	if got := names(main); !slices.Equal(got, []string{"Loose Film", "Open Film"}) || main.Films != 2 || main.Bytes != 30 || main.WatchedFilms != 1 {
		t.Errorf("main room: %v, %+v", got, main)
	}
	room, _ := s.LibraryOverview(true)
	if got := names(room); !slices.Equal(got, []string{"Room Film", "Stray Film"}) || room.Films != 2 || room.WatchedFilms != 1 {
		t.Errorf("private room: %v, %+v", got, room)
	}
}

// regression: the subtitle queue listed private shows by name in Settings.
func TestRegressionTheSubtitleQueueIsOneRooms(t *testing.T) {
	s := twoRoomLibrary(t)
	if _, err := s.DB.Exec(`INSERT INTO subtitle_queue (item_id, language, added_at) VALUES ('open', 'en', '2026-12-01'), ('room', 'en', '2026-12-01')`); err != nil {
		t.Fatal(err)
	}
	for private, want := range map[bool]string{false: "Open Film", true: "Room Film"} {
		shows, err := s.SubtitleQueueByShow(private)
		if err != nil || len(shows) != 1 || shows[0].Series != want {
			t.Errorf("private=%v: %+v %v, want only %q", private, shows, err, want)
		}
	}
}

// regression: with "Look up private libraries" off, the passes that ask about film series and
// themes still asked about every matched title there; two of them send names.
func TestRegressionASkippedLibraryIsNeverListedForLookup(t *testing.T) {
	s := twoRoomLibrary(t)
	for _, q := range []string{
		`INSERT INTO item_value (item_id, kind, value) VALUES ('open', 'provider:Tmdb', '1'), ('room', 'provider:Tmdb', '2'),
			('open', 'provider:TmdbCollection', '100'), ('room', 'provider:TmdbCollection', '200')`,
		`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('boxMain', 'BoxSet', 'Open Set', 1, NULL), ('boxRoom', 'BoxSet', 'Room Set', 1, 'fRoom')`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('open', 'provider:AniList', '11'), ('room', 'provider:AniList', '22')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	s.SetMeta(MetaAniListLibraries, "vOpen,vRoom")
	list := func() map[string][]string {
		out := map[string][]string{}
		for _, t := range s.UntaggedTitles(50) {
			out["tags"] = append(out["tags"], t[0])
		}
		series, err := s.SeriesToLookUp()
		if err != nil {
			t.Fatal(err)
		}
		for id := range series {
			out["series"] = append(out["series"], id)
		}
		for _, c := range s.EmptyCollectionsWithoutSeries() {
			out["empty"] = append(out["empty"], c.ID)
		}
		folders, _, err := s.AniListLibraries()
		if err != nil {
			t.Fatal(err)
		}
		matched, err := s.AniListMatchedIn(folders)
		if err != nil {
			t.Fatal(err)
		}
		for _, ids := range matched {
			out["anilist"] = append(out["anilist"], ids...)
		}
		s.DB.Exec(`DELETE FROM item_value WHERE kind = 'provider:TmdbCollection'`)
		for _, f := range s.FilmsNeedingSeries(50) {
			out["films"] = append(out["films"], f.ID)
		}
		s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('open', 'provider:TmdbCollection', '100'), ('room', 'provider:TmdbCollection', '200')`)
		return out
	}
	for kind, ids := range list() {
		if len(ids) != 2 {
			t.Fatalf("%s: %v with every library looked up; the fixture proves nothing", kind, ids)
		}
	}
	s.SetMeta(MetaLookupSkipped, "vRoom")
	for kind, ids := range list() {
		if len(ids) != 1 || slices.Contains(ids, "room") || slices.Contains(ids, "boxRoom") || slices.Contains(ids, "200") {
			t.Errorf("%s: %v would be asked about with the private library skipped", kind, ids)
		}
	}
	if _, chosen, _ := s.AniListLibraries(); len(chosen) != 2 {
		t.Errorf("the choice in Settings must stay as it was made: %v", chosen)
	}
}

// regression: a library switched off in Anime Franchises went on being asked about, by the
// AniList ids matched while it was on.
func TestRegressionALibrarySwitchedOffIsNotAskedAboutAgain(t *testing.T) {
	s := twoRoomLibrary(t)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('open', 'provider:AniList', '11'), ('room', 'provider:AniList', '22')`)
	for choice, want := range map[string]int{"vOpen,vRoom": 2, "vOpen": 1, "none": 0} {
		s.SetMeta(MetaAniListLibraries, choice)
		folders, _, err := s.AniListLibraries()
		if err != nil {
			t.Fatal(err)
		}
		matched, err := s.AniListMatchedIn(folders)
		if err != nil || len(matched) != want {
			t.Errorf("choice %q: %v %v, want %d entries", choice, matched, err, want)
		}
	}
	if all, _ := s.AniListMatched(); len(all) != 2 {
		t.Errorf("what is matched stays known: %v", all)
	}
}
