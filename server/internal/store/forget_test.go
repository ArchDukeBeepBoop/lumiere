package store

import (
	"io"
	"log/slog"
	"slices"
	"strings"
	"testing"
)

func must(t *testing.T, s *Store, statements ...string) {
	t.Helper()
	for _, q := range statements {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatalf("%v\n%s", err, q)
		}
	}
}

func number(t *testing.T, s *Store, query string, args ...any) (n int) {
	t.Helper()
	if err := s.DB.QueryRow(query, args...).Scan(&n); err != nil {
		t.Fatal(err)
	}
	return n
}

// Tables with an item's id that titleTables leaves out, and why.
var notForgotten = map[string]string{
	"user_data":    "what was watched outlives the file",
	"change_log":   "says that it went",
	"repair_log":   "an undo needs it",
	"play_session": "swept every night",
	"watch_order":  "belongs to the collection",
	"made_smaller": "what was freed stays freed",
}

func TestRegressionEveryTableAboutATitleIsForgottenWithIt(t *testing.T) {
	s := testStore(t)
	tables, err := s.ids(`SELECT m.name FROM sqlite_master m JOIN pragma_table_info(m.name) c ON c.name = 'item_id' WHERE m.type = 'table'`)
	if err != nil || len(tables) < 10 {
		t.Fatalf("%d tables, %v", len(tables), err)
	}
	for _, table := range tables {
		known := slices.ContainsFunc(titleTables, func(x titleTable) bool { return x.table == table })
		if !known && notForgotten[table] == "" {
			t.Errorf("%s holds rows of titles: add it to titleTables, or say here why it stays", table)
		}
	}
}

// recorded puts a row about an item in every one of its tables.
func recorded(t *testing.T, s *Store, id string) {
	t.Helper()
	must(t, s,
		`INSERT INTO image (item_id, kind, path, tag) VALUES ('`+id+`', 'Primary', '/a.jpg', 't')`,
		`INSERT INTO stream (item_id, idx, type) VALUES ('`+id+`', 0, 'Video')`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('`+id+`', 'genre', 'Drama')`,
		`INSERT INTO person (item_id, person_id, name) VALUES ('`+id+`', 'p-`+id+`', 'Someone')`,
		`INSERT INTO chapter (item_id, idx, start_ticks) VALUES ('`+id+`', 0, 0)`,
		`INSERT INTO segment (item_id, type, start_ticks, end_ticks) VALUES ('`+id+`', 'Intro', 0, 1)`,
		`INSERT INTO mkv_segment (item_id, uid, read_at) VALUES ('`+id+`', 'u', 'x')`,
		`INSERT INTO mkv_link (item_id, position, start_ns, end_ns) VALUES ('`+id+`', 0, 0, 1)`,
		`INSERT INTO loudness (item_id, size, lufs, measured_at) VALUES ('`+id+`', 1, -14, 'x')`,
		`INSERT INTO standing (item_id, source, read_at) VALUES ('`+id+`', 'tmdb', 'x')`,
		`INSERT INTO file_check (item_id, fingerprint) VALUES ('`+id+`', '1:1')`,
		`INSERT INTO artist_photo (item_id, asked_at) VALUES ('`+id+`', 'x')`,
		`INSERT INTO subtitle_queue (item_id, language, added_at) VALUES ('`+id+`', 'en', 'x')`,
		`INSERT INTO user_data (item_id, played, updated_at) VALUES ('`+id+`', 1, 'x')`,
	)
}

// left is which tables still know a title, watch history apart.
func left(t *testing.T, s *Store, id string) string {
	t.Helper()
	var out []string
	for _, x := range titleTables {
		if number(t, s, `SELECT count(*) FROM `+x.table+` WHERE item_id = ?`, id) > 0 {
			out = append(out, x.table)
		}
	}
	return strings.Join(out, " ")
}

func TestRegressionATitleTakesItsRecordsWithIt(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, library_id, is_folder) VALUES
		('film', 'Movie', 'F', 'gone', 0), ('mine', 'BoxSet', 'C', NULL, 1), ('into', 'BoxSet', 'D', NULL, 1),
		('from', 'BoxSet', 'E', NULL, 1), ('unheld', 'Movie', 'U', 'nowhere', 0), ('drop', 'Movie', 'L', 'folder', 0),
		('view', 'CollectionFolder', 'Films', NULL, 1), ('stays', 'Movie', 'S', NULL, 0)`,
		`INSERT INTO library_folder VALUES ('view', 'folder'), ('other', 'elsewhere')`)
	for _, id := range []string{"film", "mine", "from", "unheld", "drop", "stays"} {
		recorded(t, s, id)
	}
	must(t, s, `UPDATE user_data SET is_favorite = 1 WHERE item_id = 'from'`, `DELETE FROM user_data WHERE item_id = 'unheld'`)
	check := func(id string, err error) {
		t.Helper()
		if err != nil {
			t.Errorf("%s: %v", id, err)
		}
		if tables := left(t, s, id); tables != "" {
			t.Errorf("%s: rows left in %s", id, tables)
		}
	}
	check("film", s.Purge([]string{"film"}))
	check("mine", s.DeleteContainer("mine"))
	_, err := s.MergeCollection("from", "into")
	check("from", err)
	if number(t, s, `SELECT is_favorite FROM user_data WHERE item_id = 'into'`) != 1 {
		t.Error("the star did not follow the merged collection")
	}
	_, _, err = s.ForgetUnheldLibraries()
	check("unheld", err)
	check("drop", s.RemoveLibrary("view"))
	if tables := left(t, s, "stays"); len(strings.Fields(tables)) != len(titleTables) {
		t.Errorf("another title's rows went too: only %s left", tables)
	}
}

func TestRegressionLeftoversAreSweptAndNothingElse(t *testing.T) {
	s := testStore(t)
	for _, id := range []string{"here", "taken-out", "long-gone"} {
		recorded(t, s, id)
	}
	if n, err := s.SweepLeftovers(); n != 0 || err != nil {
		t.Errorf("an empty library is one that was not read: swept %d, %v", n, err)
	}
	must(t, s, `INSERT INTO item (id, type, name) VALUES ('here', 'Movie', 'H')`,
		`INSERT INTO removed_item (id, removed_at, row) VALUES ('taken-out', 'x', '{}')`,
		`INSERT INTO image (item_id, kind, path, tag) VALUES ('p-here', 'Primary', '/face.jpg', 't'), ('p-long-gone', 'Primary', '/f.jpg', 't')`,
		`INSERT INTO play_session VALUES ('1', 'here', 'x'), ('2', 'long-gone', 'x')`,
		`INSERT INTO link (parent_id, child_id) VALUES ('here', 'x'), ('long-gone', 'here'), ('taken-out', 'here')`)
	n, err := s.SweepLeftovers()
	if err != nil {
		t.Fatal(err)
	}
	if want := len(titleTables) + 3; n != want { // its rows, its actor's face, its session and its link
		t.Errorf("swept %d rows, want %d", n, want)
	}
	if left(t, s, "long-gone") != "" {
		t.Error("rows left of a title long gone")
	}
	for _, id := range []string{"here", "taken-out"} {
		if tables := left(t, s, id); len(strings.Fields(tables)) != len(titleTables) {
			t.Errorf("%s: only %s left", id, tables)
		}
	}
	if number(t, s, `SELECT count(*) FROM user_data`) != 3 {
		t.Error("watch history was swept")
	}
	if number(t, s, `SELECT count(*) FROM image WHERE item_id = 'p-here'`) != 1 {
		t.Error("the picture of someone still credited was swept")
	}
}

func TestRegressionACollectionKeepsAShowThatWasMerged(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, library_id, path, is_folder, date_created) VALUES
			('old', 'Series', 'Show', 'tv', '/A/Show', 1, '2026-01-01'), ('new', 'Series', 'Show', 'tv', '/A/Show again', 1, '2026-02-01'),
			('mine', 'BoxSet', 'Favourites of mine', NULL, NULL, 1, 'x'), ('both', 'BoxSet', 'Both', NULL, NULL, 1, 'x')`,
		`INSERT INTO item (id, type, name, library_id, parent_id, series_id, parent_index_number, index_number, is_folder) VALUES
			('e1', 'Episode', 'One', 'tv', 'old', 'old', 1, 1, 0), ('e2', 'Episode', 'Two', 'tv', 'new', 'new', 1, 2, 0)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('old', 'provider:Tmdb', '5'), ('new', 'provider:Tmdb', '5'),
			('new', 'folder:alias', '/A/Show third')`,
		`INSERT INTO user_data (item_id, is_favorite, updated_at) VALUES ('new', 1, 'x')`,
		`INSERT INTO link (parent_id, child_id, position) VALUES ('mine', 'new', 3), ('both', 'old', 0), ('both', 'new', 1)`)
	if n := s.MergeSplitShows(slog.New(slog.NewTextHandler(io.Discard, nil))); n != 1 {
		t.Fatalf("folded %d, want 1", n)
	}
	if number(t, s, `SELECT count(*) FROM link WHERE parent_id = 'mine' AND child_id = 'old' AND position = 3`) != 1 {
		t.Error("a collection made by hand lost the show")
	}
	if number(t, s, `SELECT count(*) FROM link WHERE parent_id = 'both'`) != 1 {
		t.Error("a collection that held both copies should hold the one that is left")
	}
	if number(t, s, `SELECT count(*) FROM item_value WHERE item_id = 'old' AND kind = 'folder:alias'`) != 2 {
		t.Error("a folder folded into the show before was forgotten, and would split off again")
	}
	if number(t, s, `SELECT count(*) FROM user_data WHERE item_id = 'old' AND is_favorite = 1`) != 1 {
		t.Error("its star was lost")
	}

	// The same for two rows of one file, and for a hollow show.
	legacy := legacyStore(t)
	must(t, legacy, `INSERT INTO item (id, type, name, path, is_folder) VALUES ('a', 'Movie', 'F', '/f.mkv', 0), ('b', 'Movie', 'F', '/f.mkv', 0)`,
		`INSERT INTO link (parent_id, child_id) VALUES ('c', 'b')`)
	if _, err := legacy.MergeTwins(); err != nil {
		t.Fatal(err)
	}
	if number(t, legacy, `SELECT count(*) FROM link WHERE parent_id = 'c' AND child_id = 'a'`) != 1 {
		t.Error("a collection lost the film whose second row went")
	}
}

func TestRegressionTwoShowsOfOneNameStayTwo(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, library_id, is_folder) VALUES ('full', 'Series', 'Show', 'tv', 1),
			('other', 'Series', 'Show', 'tv', 1), ('same', 'Series', 'Show', 'tv', 1)`,
		`INSERT INTO item (id, type, name, series_id, is_folder) VALUES ('e', 'Episode', 'One', 'full', 0)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('full', 'provider:Tmdb', '1'), ('other', 'provider:Tmdb', '2'),
			('same', 'provider:Tmdb', '1'), ('same', 'provider:Tvdb', '9'), ('full', 'provider:Tvdb', '8')`,
		`INSERT INTO link (parent_id, child_id) VALUES ('c', 'same')`)
	if n, err := s.MergeEmptySeries(); n != 1 || err != nil {
		t.Errorf("merged %d, %v, want the one with the same match", n, err)
	}
	if number(t, s, `SELECT count(*) FROM item WHERE id = 'other'`) != 1 {
		t.Error("a show matched to another entry was merged for its name")
	}
	if number(t, s, `SELECT count(*) FROM item_value WHERE item_id = 'full' AND kind LIKE 'provider:%'`) != 2 {
		t.Error("the show has two matches in one database")
	}
	if number(t, s, `SELECT count(*) FROM link WHERE parent_id = 'c' AND child_id = 'full'`) != 1 {
		t.Error("a collection lost the show")
	}
}

func TestRegressionTheLastEpisodeTakesItsShowAndBringsItBack(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1), ('album', 'MusicAlbum', 'Album', 1)`,
		`INSERT INTO item (id, type, name, parent_id, series_id, is_folder) VALUES ('s1', 'Season', 'Season 1', 'show', 'show', 1),
			('s2', 'Season', 'Season 2', 'show', 'show', 1)`,
		`INSERT INTO item (id, type, name, parent_id, season_id, series_id, is_folder) VALUES
			('e1', 'Episode', 'One', 's1', 's1', 'show', 0), ('e2', 'Episode', 'Two', 's2', 's2', 'show', 0)`,
		`INSERT INTO item (id, type, name, parent_id, is_folder) VALUES ('t1', 'Audio', 'Song', 'album', 0)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('show', 'provider:Tmdb', '5')`)
	remove := func(id string, want int) {
		t.Helper()
		if n, err := s.Remove(id); n != want || err != nil {
			t.Fatalf("removing %s took %d rows, %v, want %d", id, n, err, want)
		}
	}
	remove("e1", 2) // and its season, but not the show
	must(t, s, `UPDATE removed_item SET removed_at = '2026-01-01T00:00:00Z'`)
	remove("e2", 3)
	if _, err := s.DropEmptySeries(); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Restore("e1"); err != nil {
		t.Fatal(err)
	}
	if n := number(t, s, `SELECT count(*) FROM item e JOIN item s ON s.id = e.season_id JOIN item p ON p.id = e.series_id
		JOIN item_value v ON v.item_id = p.id AND v.kind = 'provider:Tmdb' WHERE e.id = 'e1'`); n != 1 {
		t.Error("the restored episode belongs to no show, or its show lost its match")
	}
	if number(t, s, `SELECT count(*) FROM item WHERE id IN ('e2', 's2')`) != 0 {
		t.Error("the other episode came back uninvited")
	}
	remove("t1", 2)
	if n, err := s.Restore("t1"); n != 2 || err != nil {
		t.Errorf("a track came back without its album: %d rows, %v", n, err)
	}
}

func TestRegressionTheNameUndoneIsTheLastOne(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, path) VALUES ('a', 'Episode', 'Show - 1x01 - One', '/1'), ('b', 'Episode', 'Show - 1x02 - Two', '/2')`)
	files := func() {
		t.Helper()
		if n, err := s.TitleAllFromFilenames(); n != 2 || err != nil {
			t.Fatal(n, err)
		}
	}
	files()
	must(t, s, `UPDATE item SET name = 'Show - 1x01 - Uno' WHERE id = 'a'`, `UPDATE item SET name = 'Show - 1x02 - Dos' WHERE id = 'b'`)
	files()
	if number(t, s, `SELECT count(*) FROM item_value WHERE kind = 'name:before-file-title'`) != 2 {
		t.Error("an episode has two names from before")
	}
	must(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('b', 'lock:name', '1')`)
	if n, err := s.UndoFileTitles(); n != 1 || err != nil {
		t.Errorf("undone %d, %v, want the one that is not locked", n, err)
	}
	if number(t, s, `SELECT count(*) FROM item WHERE name IN ('Show - 1x01 - Uno', 'Dos')`) != 2 {
		t.Error("the name put back is not the one that was replaced last, or a locked name was changed")
	}
}

func TestRegressionEpisodesCarryTheirShowsNameNow(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name) VALUES ('show', 'Series', 'Working title')`,
		`INSERT INTO item (id, type, name, series_id, series_name) VALUES ('e', 'Episode', 'One', 'show', 'Working title')`,
		`UPDATE item SET name = 'Real title' WHERE id = 'show'`)
	name := `SELECT count(*) FROM item WHERE id = 'e' AND series_name = 'Real title'`
	if number(t, s, name) != 1 {
		t.Error("the show was renamed and its episodes were not")
	}
	must(t, s, `UPDATE item SET series_name = 'Working title' WHERE id = 'e'`)
	if err := LinkEpisodes(s.DB); err != nil {
		t.Fatal(err)
	}
	if number(t, s, name) != 1 {
		t.Error("an episode left with the old name keeps it")
	}
}
