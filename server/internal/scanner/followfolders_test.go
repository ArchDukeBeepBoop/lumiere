package scanner

import (
	"database/sql"
	"io"
	"log/slog"
	"testing"
)

// episodes adds a show and its files, numbered as the scan numbered them:
// by the name where it states a season and an episode, else by the folder.
func episodes(t *testing.T, db *sql.DB, series, folder string, files map[string][2]int) {
	t.Helper()
	db.Exec(`INSERT INTO item (id, type, name, library_id, path, is_folder) VALUES (?, 'Series', ?, 'lib', ?, 1)
		ON CONFLICT DO NOTHING`, series, series, folder)
	for path, n := range files {
		if _, err := db.Exec(`INSERT INTO item (id, type, name, series_id, parent_index_number, index_number, path, overview, is_folder)
			VALUES (?, 'Episode', 'named as before', ?, ?, ?, ?, 'synopsis as before', 0)`,
			series+":"+path, series, n[0], n[1], folder+"/"+path); err != nil {
			t.Fatal(err)
		}
	}
}

func at(t *testing.T, db *sql.DB, series, path string) [2]int {
	t.Helper()
	s, e, _ := numbers(t, db, series+":"+path)
	return [2]int{s, e}
}

func TestSeasonFoldersTakeTheirStrays(t *testing.T) {
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))

	t.Run("regression: As a Reincarnated Aristocrat's 1x20–1x24 are Season 2's 8th to 12th", func(t *testing.T) {
		db := testScanner(t).Store.DB
		episodes(t, db, "ars", "/a/Aristocrat", map[string][2]int{
			"Season 1/Aristocrat - 1x01 - Reincarnation and Appraisal.mkv": {1, 1},
			"Season 1/Aristocrat - 1x12 - Oath.mkv":                        {1, 12},
			"Season 2/Tensei Kizoku - S02E01.mkv":                          {2, 1},
			"Season 2/Tensei Kizoku - S02E07.mkv":                          {2, 7},
			"Season 2/Aristocrat - 1x20 - Family.mkv":                      {1, 20},
			"Season 2/Aristocrat - 1x24 - Entrusted Feelings.mkv":          {1, 24},
			"Season 3/Aristocrat - 3x01 - Headman.mkv":                     {3, 1},
		})
		if n, err := followSeasonFolders(db, quiet); err != nil || n != 2 {
			t.Fatalf("moved %d (%v), want 2", n, err)
		}
		for path, want := range map[string][2]int{
			"Season 2/Aristocrat - 1x20 - Family.mkv":             {2, 8},
			"Season 2/Aristocrat - 1x24 - Entrusted Feelings.mkv": {2, 12},
			"Season 2/Tensei Kizoku - S02E01.mkv":                 {2, 1},
			"Season 1/Aristocrat - 1x12 - Oath.mkv":               {1, 12},
			"Season 3/Aristocrat - 3x01 - Headman.mkv":            {3, 1},
		} {
			if got := at(t, db, "ars", path); got != want {
				t.Errorf("%s is S%dE%d, want S%dE%d", path, got[0], got[1], want[0], want[1])
			}
		}
		// Counted on: TMDB's long season named it by its own place, so the
		// title it has is its own.
		var name string
		db.QueryRow(`SELECT name FROM item WHERE id = 'ars:Season 2/Aristocrat - 1x20 - Family.mkv'`).Scan(&name)
		if name != "named as before" {
			t.Errorf("a counted-on episode lost its title: %q", name)
		}
		if again, _ := followSeasonFolders(db, quiet); again != 0 {
			t.Errorf("a second pass moved %d", again)
		}
	})

	t.Run("regression: Gundam SEED Destiny's S01E01 under Season 2 is Season 2's first, named again", func(t *testing.T) {
		db := testScanner(t).Store.DB
		episodes(t, db, "seed", "/a/Gundam SEED", map[string][2]int{
			"Season 1/Gundam SEED - S01E01.mkv":  {1, 1},
			"Season 1/Gundam SEED - S01E02.mkv":  {1, 2},
			"Season 2/SEED Destiny - S01E01.mkv": {1, 1},
			"Season 2/SEED Destiny - S01E02.mkv": {1, 2},
		})
		followSeasonFolders(db, quiet)
		if got := at(t, db, "seed", "Season 2/SEED Destiny - S01E01.mkv"); got != [2]int{2, 1} {
			t.Errorf("Destiny's first is S%dE%d, want S2E1", got[0], got[1])
		}
		if got := at(t, db, "seed", "Season 1/Gundam SEED - S01E01.mkv"); got != [2]int{1, 1} {
			t.Errorf("SEED's first moved to S%dE%d", got[0], got[1])
		}
		// It was named as SEED's episode of the same number.
		var overview sql.NullString
		db.QueryRow(`SELECT overview FROM item WHERE id = 'seed:Season 2/SEED Destiny - S01E01.mkv'`).Scan(&overview)
		if overview.Valid {
			t.Errorf("Destiny's first kept SEED's synopsis: %q", overview.String)
		}
	})

	t.Run("JJK's 1x25 under Season 2, named throughout by TMDB's one long season, keeps that number", func(t *testing.T) {
		db := testScanner(t).Store.DB
		episodes(t, db, "jjk", "/a/JUJUTSU KAISEN", map[string][2]int{
			"Season 1/JUJUTSU KAISEN - 1x24 - Accomplices.mkv":      {1, 24},
			"Season 2/JUJUTSU KAISEN - 1x25 - Hidden Inventory.mkv": {1, 25},
		})
		if n, _ := followSeasonFolders(db, quiet); n != 0 {
			t.Errorf("moved %d of a show TMDB names by its long season", n)
		}
		// Set to another of TMDB's orders, the folders are the seasons.
		db.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('jjk', 'tmdb:episodegroup', 'g')`)
		followSeasonFolders(db, quiet)
		if got := at(t, db, "jjk", "Season 2/JUJUTSU KAISEN - 1x25 - Hidden Inventory.mkv"); got != [2]int{2, 1} {
			t.Errorf("under a chosen order 1x25 is S%dE%d, want S2E1", got[0], got[1])
		}
	})

	t.Run("a later season's file in an earlier folder keeps its name's season", func(t *testing.T) {
		db := testScanner(t).Store.DB
		episodes(t, db, "fbi", "/tv/FBI", map[string][2]int{
			"Season 4/FBI - 4x01 - Hostage.mkv":      {4, 1},
			"Season 4/FBI - 5x03 - Prodigal Son.mkv": {5, 3},
		})
		followSeasonFolders(db, quiet)
		if got := at(t, db, "fbi", "Season 4/FBI - 5x03 - Prodigal Son.mkv"); got != [2]int{5, 3} {
			t.Errorf("5x03 became S%dE%d", got[0], got[1])
		}
	})

	t.Run("a folder only a looser name repeats is left alone", func(t *testing.T) {
		// Tales of Wedding Rings: its Season 1 folder holds `S2 - 01`, which
		// states no episode the strict patterns read; its Season 2 folder `1x01`.
		db := testScanner(t).Store.DB
		episodes(t, db, "rings", "/a/Rings", map[string][2]int{
			"Season 1/Kekkon Yubiwa Monogatari S2 - 01.mkv": {1, 1},
			"Season 2/Rings - 1x01 - Episode 1.mkv":         {1, 1},
		})
		if n, _ := followSeasonFolders(db, quiet); n != 0 {
			t.Errorf("moved %d on a looser name's say-so", n)
		}
	})

	t.Run("a move that would put two episodes on one number is not made", func(t *testing.T) {
		db := testScanner(t).Store.DB
		episodes(t, db, "ars", "/a/Aristocrat", map[string][2]int{
			"Season 1/Aristocrat - 1x12 - Oath.mkv":   {1, 12},
			"Season 2/Tensei Kizoku - S02E08.mkv":     {2, 8},
			"Season 2/Aristocrat - 1x20 - Family.mkv": {1, 20},
		})
		if n, _ := followSeasonFolders(db, quiet); n != 0 {
			t.Errorf("moved %d onto a held number", n)
		}
		if left, _ := CountFolderStrays(db); left != 0 {
			t.Errorf("%d counted as waiting, but none can move", left)
		}
	})
}
