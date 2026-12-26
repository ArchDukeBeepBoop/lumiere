package scanner

import (
	"io"
	"log/slog"
	"testing"

	"lumiere-server/internal/store"
)

func TestRegressionTheSeasonsNumberIsNotTheEpisodes(t *testing.T) {
	for name, want := range map[string]struct {
		season, episode int
		title           string
	}{
		"Show of Rites - Season 1 - 7 - The Honour.mkv":        {1, 7, "The Honour"},
		"Show of Rites - Season 1 - 10 -  Plague Song.mkv":     {1, 10, "Plague Song"},
		"Show of Rites - Season 1 - 4 – Scourge.mkv":           {1, 4, "Scourge"},
		"Show of Rites - Season 2 - Episode 1. Hunter.mkv":     {2, 1, "Hunter"},
		"Show of Rites - 1 - 3 – On Her Blindness.mkv":         {1, 3, "On Her Blindness"},
		"Show of Rites - 1 - 9 - A Corpse Like All Others.mkv": {1, 9, "A Corpse Like All Others"},
	} {
		s, e, ok := store.ParseEpisodeNumbering(name)
		if !ok || s != want.season || e != want.episode {
			t.Errorf("%s read as S%dE%d (%v)", name, s, e, ok)
		}
		if got, _ := store.TitleFromFilename(name[:len(name)-4]); got != want.title {
			t.Errorf("%s titled %q, want %q", name, got, want.title)
		}
	}
	for _, name := range []string{"Show - Season 1 - Final Cut.mkv", "Show - 1 - Show – Final Cut.mkv",
		"Show - 401 - No Escape.mkv", "Show - 12 - 24 Hours Later.mkv", "Show - Season 1 - 100 Clues.mkv"} {
		if s, e, ok := store.ParseEpisodeNumbering(name); ok {
			t.Errorf("%s states no season and episode, read as S%dE%d", name, s, e)
		}
	}
	if n := episodeFromName("Show - Season 2 - Final Cut"); n != 0 {
		t.Errorf("a season's number was taken for an episode's: %d", n)
	}
}

func TestRegressionEpisodesGivenTheirSeasonsNumberAreRepaired(t *testing.T) {
	db := testScanner(t).Store.DB
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := db.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('s', 'Series', 'Rites', 'lib', '/w/Rites', 1)`)
	for i, id := range []string{"z1", "z2"} {
		exec(`INSERT INTO item (id, type, name, series_id, parent_id, index_number, is_folder) VALUES (?, 'Season', ?, 's', 's', ?, 1)`, id, id, i+1)
	}
	add := func(id string, season int, file string) {
		z := []string{"", "z1", "z2"}[season]
		exec(`INSERT INTO item (id, type, name, series_id, season_id, parent_id, parent_index_number, index_number, path, overview, is_folder)
			VALUES (?, 'Episode', 'Blood and Duty', 's', ?, ?, ?, ?, ?, 'The first episode', 0)`, id, z, z, season, season, "/w/Rites/"+file)
	}
	add("one", 1, "Rites - Season 1 - 1 - Blood and Duty.mkv")
	add("two", 1, "Rites - Season 1 - 2 - The Silent City.mkv")
	add("ten", 1, "Rites - Season 1 - 10 - Reborn.mkv")
	add("cut", 1, "Rites - Season 1 - Rites – Final Cut.mkv")
	add("two-one", 2, "Rites - Season 2 - Episode 1. Hunter.mkv")
	add("two-two", 2, "Rites - Season 2 - Episode 2. Eternal.mkv")

	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	if n, err := renumberSeasonNumbered(db, quiet); err != nil || n != 4 {
		t.Fatalf("repaired %d (%v), want 4", n, err)
	}
	for id, want := range map[string][2]int{"one": {1, 1}, "two": {1, 2}, "ten": {1, 10}, "cut": {1, -1}, "two-one": {2, 1}, "two-two": {2, 2}} {
		if s, e, _ := numbers(t, db, id); s != want[0] || e != want[1] {
			t.Errorf("%s is S%dE%d, want %v", id, s, e, want)
		}
	}
	read := func(id string) (name, overview string) {
		db.QueryRow(`SELECT name, COALESCE(overview, '') FROM item WHERE id = ?`, id).Scan(&name, &overview)
		return
	}
	if name, overview := read("cut"); name != "Final Cut" || overview != "" {
		t.Errorf("the final cut is %q, %q", name, overview)
	}
	if _, overview := read("two"); overview != "" {
		t.Error("episode 2 kept episode 1's synopsis")
	}
	if name, overview := read("one"); name != "Blood and Duty" || overview == "" {
		t.Error("the real first episode was touched")
	}
	if n, err := renumberSeasonNumbered(db, quiet); err != nil || n != 0 {
		t.Errorf("a second pass repaired %d more (%v)", n, err)
	}
	if n, _ := CountSeasonNumbered(db); n != 0 {
		t.Errorf("%d left", n)
	}
}
