package scanner

import (
	"database/sql"
	"io"
	"log/slog"
	"strings"
	"testing"
)

// Rows as the Jellyfin import left them: its own ids, its reading of the number.
func absoluteFixture(t *testing.T) *sql.DB {
	t.Helper()
	db := testScanner(t).Store.DB
	for _, q := range []string{
		`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('op', 'Series', 'One Piece', 'lib', '/a/One Piece (1999)', 1)`,
		`INSERT INTO item (id, type, name, series_id, parent_id, index_number, is_folder) VALUES ('op-s4', 'Season', 'Season 4', 'op', 'op', 4, 1)`,
		`INSERT INTO item (id, type, name, series_id, season_id, parent_id, parent_index_number, index_number, path, overview, premiere_date, is_folder)
		 VALUES ('jf401', 'Episode', 'A Title From Another Episode', 'op', 'op-s4', 'op-s4', 4, 1,
		         '/a/One Piece (1999)/Season 11 - Sabaody Archipelago/One Piece - 401 - No Escape!.mkv', 'Another episode''s synopsis', '2023-07-04', 0)`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('jf401', 'episode:enriched', 'x'), ('jf401', 'credits:asked', 'x')`,
		`INSERT INTO person (item_id, person_id, name, role, type, sort_order) VALUES ('jf401', 'p1', 'A Guest', 'Someone', 'GuestStar', 0)`,
		`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('jf401', 'Primary', 0, '/data/images/metadata/jf401-primary.jpg', 't')`,
		`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('dc', 'Series', 'Detective Conan', 'lib', '/a/Detective Conan', 1)`,
		`INSERT INTO item (id, type, name, series_id, parent_id, index_number, is_folder) VALUES ('dc-s0', 'Season', 'Specials', 'dc', 'dc', 0, 1)`,
		`INSERT INTO item (id, type, name, series_id, season_id, parent_id, parent_index_number, index_number, path, is_folder)
		 VALUES ('jf22', 'Episode', 'Fatuous Detective!? Kogoro Mouri', 'dc', 'dc-s0', 'dc-s0', 0, 22,
		         '/a/Detective Conan/Season 1/Detective Conan - 0022 - The Hotel Party Murder Case (Part 1).mkv', 0)`,
	} {
		if _, err := db.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	return db
}

func numbers(t *testing.T, db *sql.DB, id string) (season, episode int, seasonName string) {
	t.Helper()
	db.QueryRow(`SELECT COALESCE(e.parent_index_number, -1), COALESCE(e.index_number, -1), COALESCE(z.name, '')
		FROM item e LEFT JOIN item z ON z.id = e.season_id WHERE e.id = ?`, id).Scan(&season, &episode, &seasonName)
	return
}

func TestAbsoluteNumbersTheImportMisread(t *testing.T) {
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))

	t.Run("regression: One Piece's 401 is episode 401 of its folder's season, not S4E01", func(t *testing.T) {
		db := absoluteFixture(t)
		if n, err := renumberAbsoluteMisreads(db, quiet); err != nil || n != 2 {
			t.Fatalf("renumbered %d (%v), want 2", n, err)
		}
		if s, e, name := numbers(t, db, "jf401"); s != 11 || e != 401 || name != "Season 11" {
			t.Errorf("401 is S%dE%d in %q, want S11E401 in Season 11", s, e, name)
		}
	})

	t.Run("regression: Conan's 0022 leaves Specials for Season 1, episode 22", func(t *testing.T) {
		db := absoluteFixture(t)
		renumberAbsoluteMisreads(db, quiet)
		if s, e, name := numbers(t, db, "jf22"); s != 1 || e != 22 || name != "Season 1" {
			t.Errorf("0022 is S%dE%d in %q, want S1E22 in Season 1", s, e, name)
		}
	})

	t.Run("what the wrong episode lent is given up, so it is named again", func(t *testing.T) {
		db := absoluteFixture(t)
		renumberAbsoluteMisreads(db, quiet)
		var name string
		var overview, aired sql.NullString
		db.QueryRow(`SELECT name, overview, premiere_date FROM item WHERE id = 'jf401'`).Scan(&name, &overview, &aired)
		if !strings.Contains(name, "401") || overview.Valid || aired.Valid {
			t.Errorf("kept %q / %v / %v; want the file's own name, no synopsis, no air date", name, overview, aired)
		}
		var marks, people, stills, replaceable int
		db.QueryRow(`SELECT count(*) FROM item_value WHERE item_id = 'jf401' AND kind IN ('episode:enriched', 'credits:asked')`).Scan(&marks)
		db.QueryRow(`SELECT count(*) FROM person WHERE item_id = 'jf401'`).Scan(&people)
		db.QueryRow(`SELECT count(*) FROM image WHERE item_id = 'jf401'`).Scan(&stills)
		db.QueryRow(`SELECT count(*) FROM item_value WHERE item_id = 'jf401' AND kind = 'name:replaceable'`).Scan(&replaceable)
		// The picture stays for the naming pass to fetch over: dropping it left
		// 306 episodes blank in the trial.
		if marks != 0 || people != 0 || stills != 1 || replaceable != 1 {
			t.Errorf("marks %d, credits %d, pictures %d, replaceable %d; want 0, 0, 1, 1", marks, people, stills, replaceable)
		}
	})

	t.Run("a title someone locked is kept", func(t *testing.T) {
		db := absoluteFixture(t)
		db.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('jf22', 'lock:name', '1')`)
		renumberAbsoluteMisreads(db, quiet)
		var name string
		db.QueryRow(`SELECT name FROM item WHERE id = 'jf22'`).Scan(&name)
		if name != "Fatuous Detective!? Kogoro Mouri" {
			t.Errorf("a locked title became %q", name)
		}
	})

	t.Run("a number anyone else set is left alone", func(t *testing.T) {
		db := absoluteFixture(t)
		db.Exec(`UPDATE item SET parent_index_number = 3, index_number = 5 WHERE id = 'jf401'`)
		renumberAbsoluteMisreads(db, quiet)
		if s, e, _ := numbers(t, db, "jf401"); s != 3 || e != 5 {
			t.Errorf("S3E5, not Jellyfin's reading of 401, became S%dE%d", s, e)
		}
	})

	t.Run("a name that states its season and episode is not an absolute number", func(t *testing.T) {
		db := absoluteFixture(t)
		db.Exec(`UPDATE item SET parent_index_number = 2, index_number = 5,
			path = '/a/One Piece (1999)/Season 11 - Sabaody Archipelago/One Piece - S02E05 - 205 .mkv' WHERE id = 'jf401'`)
		renumberAbsoluteMisreads(db, quiet)
		if s, e, _ := numbers(t, db, "jf401"); s != 2 || e != 5 {
			t.Errorf("S02E05 became S%dE%d", s, e)
		}
	})

	t.Run("a place another episode holds is not taken, and a second pass changes nothing", func(t *testing.T) {
		db := absoluteFixture(t)
		db.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder)
			VALUES ('held', 'Episode', 'x', 'op', 11, 401, '/a/One Piece (1999)/elsewhere.mkv', 0)`)
		if n, _ := renumberAbsoluteMisreads(db, quiet); n != 1 {
			t.Errorf("renumbered %d, want only Conan's", n)
		}
		if s, e, _ := numbers(t, db, "jf401"); s != 4 || e != 1 {
			t.Errorf("moved onto a held place: S%dE%d", s, e)
		}
		if again, _ := renumberAbsoluteMisreads(db, quiet); again != 0 {
			t.Errorf("a second pass renumbered %d", again)
		}
		if left, _ := CountAbsoluteMisreads(db); left != 1 {
			t.Errorf("%d left to renumber, want the one whose place is held", left)
		}
	})

	t.Run("regression: Conan's 0001 takes Season 1's first as 0101, misread as S1E01, leaves it", func(t *testing.T) {
		// In the trial, 31 of Conan's were held back by misreads of their own
		// show that were about to move out of the way.
		db := absoluteFixture(t)
		db.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder) VALUES
			('jf1', 'Episode', 'x', 'dc', 0, 1, '/a/Detective Conan/Season 1/Detective Conan - 0001 - The Roller Coaster Murder Case.mkv', 0),
			('jf101', 'Episode', 'x', 'dc', 1, 1, '/a/Detective Conan/Season 1/Detective Conan - 0101 - The Four Porsches (Part 2).mkv', 0)`)
		renumberAbsoluteMisreads(db, quiet)
		for id, want := range map[string][2]int{"jf1": {1, 1}, "jf101": {1, 101}} {
			if s, e, _ := numbers(t, db, id); s != want[0] || e != want[1] {
				t.Errorf("%s is S%dE%d, want S%dE%d", id, s, e, want[0], want[1])
			}
		}
	})

	t.Run("one held back keeps its place, and holds back whichever wanted it", func(t *testing.T) {
		db := absoluteFixture(t)
		db.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder) VALUES
			('jf1', 'Episode', 'x', 'dc', 0, 1, '/a/Detective Conan/Season 1/Detective Conan - 0001 - The Roller Coaster Murder Case.mkv', 0),
			('jf101', 'Episode', 'x', 'dc', 1, 1, '/a/Detective Conan/Season 1/Detective Conan - 0101 - The Four Porsches (Part 2).mkv', 0),
			('stays', 'Episode', 'x', 'dc', 1, 101, '/a/Detective Conan/Season 1/A file numbered by hand.mkv', 0)`)
		renumberAbsoluteMisreads(db, quiet)
		for id, want := range map[string][2]int{"jf1": {0, 1}, "jf101": {1, 1}, "stays": {1, 101}} {
			if s, e, _ := numbers(t, db, id); s != want[0] || e != want[1] {
				t.Errorf("%s is S%dE%d, want S%dE%d", id, s, e, want[0], want[1])
			}
		}
	})

	t.Run("regression: a number that begins a title is the title's, and a special keeps its own", func(t *testing.T) {
		// Psych: the first version moved this to Specials' 100th.
		db := absoluteFixture(t)
		db.Exec(`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES ('psych', 'Series', 'Psych', 'lib', '/tv/Psych', 1)`)
		db.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, is_folder) VALUES
			('clues', 'Episode', 'x', 'psych', 1, 0, '/tv/Psych/Specials/Psych - Special 3 - 100 Clues - Alternate Ending.mkv', 0),
			('title', 'Episode', 'x', 'psych', 1, 0, '/tv/Psych/Season 7/Psych - 100 Clues.mkv', 0)`)
		renumberAbsoluteMisreads(db, quiet)
		for _, id := range []string{"clues", "title"} {
			if s, e, _ := numbers(t, db, id); s != 1 || e != 0 {
				t.Errorf("%s was renumbered to S%dE%d", id, s, e)
			}
		}
	})

	t.Run("a creditless song filed as an episode holds no number", func(t *testing.T) {
		db := absoluteFixture(t)
		db.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, extra_type, is_folder)
			VALUES ('ncop', 'Episode', 'x', 'dc', 1, 22, '/a/Detective Conan/NC/NCOP/01 - Mune ga Dokidoki.mkv', 'Clip', 0)`)
		renumberAbsoluteMisreads(db, quiet)
		if s, e, _ := numbers(t, db, "jf22"); s != 1 || e != 22 {
			t.Errorf("0022 is S%dE%d; an extra on its number held it back", s, e)
		}
	})
}
