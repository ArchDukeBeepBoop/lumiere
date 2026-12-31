package scanner

import (
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"regexp"
	"testing"
)

// regression: a new episode went to the first season called "Season 1". With two of them it
// could be the other cut's, and a season somebody had renamed was made again beside itself.
func TestRegressionANewEpisodeGoesToItsFoldersSeason(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Show/Season 1/Show - 1x02.mkv", "Show/Season 1 (Grey)/Show - 1x01.mkv", "Show/Book One - Water/Show - 7x01.mkv",
		"Show/Season 22 - Egghead/Show - 22x01.mkv", "Show/Season 3/Show - 3x01.mkv", "Show/Season 3 Part 2/Show - 3x09.mkv",
		"Show/Show - 5x02.mkv", "Show/Season 5/note.txt")
	show := filepath.Join(root, "Show")
	db := s.Store.DB
	db.Exec(`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('show', 'Series', 'Show', 'lib', ?, 1)`, show)
	for _, z := range []struct {
		id, name, folder string
		number           any
	}{
		{"colour", "Season 1", "Season 1", 1}, {"grey", "Season 1", "Season 1 (Grey)", 1}, {"water", "Book One - Water", "Book One - Water", nil},
		{"egghead", "The Egghead Arc", "Season 22 - Before", 22}, {"three", "The Third", "Season 3", 3}, {"five", "The Fifth", "Season 5", 5},
	} {
		if _, err := db.Exec(`INSERT INTO item (id, type, name, parent_id, series_id, path, index_number, is_folder, library_id)
			VALUES (?, 'Season', ?, 'show', 'show', ?, ?, 1, 'lib')`, z.id, z.name, filepath.Join(show, z.folder), z.number); err != nil {
			t.Fatal(err)
		}
	}
	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	for file, want := range map[string]string{
		"Season 1/Show - 1x02.mkv": "colour", "Season 1 (Grey)/Show - 1x01.mkv": "grey", "Book One - Water/Show - 7x01.mkv": "water",
		"Season 22 - Egghead/Show - 22x01.mkv": "egghead", // its own folder was renamed
		"Season 3/Show - 3x01.mkv":             "three",
		"Show - 5x02.mkv":                      "five", // in no folder of its own
	} {
		var season string
		db.QueryRow(`SELECT season_id FROM item WHERE path = ?`, filepath.Join(show, file)).Scan(&season)
		if season != want {
			t.Errorf("%s went to %q, want %s", file, season, want)
		}
	}
	// Another folder beside a season's own is another part of it, and is one until the repair
	// has compared their episodes.
	var part string
	db.QueryRow(`SELECT season_id FROM item WHERE path = ?`, filepath.Join(show, "Season 3 Part 2/Show - 3x09.mkv")).Scan(&part)
	if part == "three" || part == "" {
		t.Errorf("the second part went to %q", part)
	}
}

// regression: an episode whose show was gone was on no page, and nothing ever filed it again.
func TestRegressionAnEpisodeIsGivenItsShowAgain(t *testing.T) {
	s := testScanner(t)
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	root := makeTree(t, "The Paper/Season 1/The Paper - 1x09.mkv", "The Paper/Season 1/The Paper - 1x10.mkv", "Odd/a.mkv")
	db := s.Store.DB
	file := func(p string) string { return filepath.Join(root, p) }
	for _, q := range []struct {
		q    string
		args []any
	}{
		{`INSERT INTO item (id, type, name, path, is_folder) VALUES ('lib', 'Folder', 'TV', ?, 1)`, []any{root}},
		{`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('paper', 'Series', 'The Paper', 'lib', ?, 1)`, []any{file("The Paper")}},
		{`INSERT INTO item (id, type, name, parent_id, index_number, is_folder) VALUES ('s1', 'Season', 'Season 1', 'paper', 1, 1), ('stray', 'Season', 'Season 1', 'lib', 1, 1)`, nil},
		{`INSERT INTO item (id, type, name, library_id, parent_id, season_id, series_id, series_name, parent_index_number, index_number, path, is_folder)
			VALUES ('nine', 'Episode', 'Nine', 'lib', 's1', 's1', 'paper', 'The Paper', 1, 9, ?, 0), ('ten', 'Episode', 'Ten', 'lib', 'stray', 'stray', 'gone', 'Old', 1, 10, ?, 0),
			       ('odd', 'Episode', 'Odd', 'lib', 'stray2', 'stray2', 'gone', 'Old', 1, 1, ?, 0)`,
			[]any{file("The Paper/Season 1/The Paper - 1x09.mkv"), file("The Paper/Season 1/The Paper - 1x10.mkv"), file("Odd/a.mkv")}},
		{`INSERT INTO image (item_id, kind, path, tag) VALUES ('stray', 'Primary', '/p.jpg', 't')`, nil},
	} {
		if _, err := db.Exec(q.q, q.args...); err != nil {
			t.Fatal(err)
		}
	}
	if n, err := findLostShows(db, quiet); n != 1 || err != nil {
		t.Fatalf("found %d (%v), want 1", n, err)
	}
	var show, name, season string
	db.QueryRow(`SELECT series_id, series_name, season_id FROM item WHERE id = 'ten' AND parent_id = season_id`).Scan(&show, &name, &season)
	if show != "paper" || name != "The Paper" || season != "s1" {
		t.Errorf("the tenth is in %q (%s), season %q", show, name, season)
	}
	var left int
	db.QueryRow(`SELECT (SELECT count(*) FROM item WHERE id = 'stray') + (SELECT count(*) FROM image)`).Scan(&left)
	if left != 0 {
		t.Error("the empty season it was in is still there")
	}
	if n, _ := findLostShows(db, quiet); n != 0 {
		t.Errorf("a second run found %d", n)
	}
}

// regression: a film made an episode, and a video put back in its folder, lost the name
// somebody had typed for it.
var typedOver = regexp.MustCompile(`UPDATE item SET[^\x60]*\bname = [?]`)

func TestRegressionANameSomebodyTypedStays(t *testing.T) {
	s := testScanner(t)
	db := s.Store.DB
	db.Exec(`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('mine', 'Movie', 'My Title', 'lib', '/v/Show/Show Episode 1.mkv', 0),
		('auto', 'Movie', 'Show Episode 2', 'lib', '/v/Show/Show Episode 2.mkv', 0)`)
	db.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('mine', 'lock:name', '1')`)
	for id, n := range map[string]int{"mine": 1, "auto": 2} {
		layout := Layout{Kind: KindEpisode, Series: "Show", SeriesPath: "/v/Show", Season: 1, Episode: n}
		if err := foldOne(db, id, "/v/Show/x.mkv", "lib", layout); err != nil {
			t.Fatal(err)
		}
	}
	var mine, auto, kind string
	db.QueryRow(`SELECT name, type FROM item WHERE id = 'mine'`).Scan(&mine, &kind)
	db.QueryRow(`SELECT name FROM item WHERE id = 'auto'`).Scan(&auto)
	if mine != "My Title" || kind != "Episode" || auto != "Episode 2" {
		t.Errorf("%s (%s) and %s", mine, kind, auto)
	}
	for _, f := range []string{"unfold.go", "foldershows.go"} {
		if body, _ := os.ReadFile(f); typedOver.Match(body) {
			t.Errorf("%s writes a name without looking at its lock: use rename", f)
		}
	}
}
