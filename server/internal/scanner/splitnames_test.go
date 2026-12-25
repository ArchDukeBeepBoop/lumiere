package scanner

import (
	"fmt"
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"testing"
)

// regression: "Dark" took in "Dark Matter" and its match, and the next season
// of Dark Matter went to "Dark Matter (2015)" (2026-12-25).
func TestRegressionAShowIsNotPartOfOneWhoseNameBeginsIt(t *testing.T) {
	s := testScanner(t)
	db := s.Store.DB
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := db.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO item (id, type, name, path, is_folder) VALUES ('tv', 'Folder', 'TV', '/M/TV', 1)`)
	show := func(id, name, folder string, year int) {
		exec(`INSERT INTO item (id, type, name, library_id, path, production_year, is_folder, date_created)
			VALUES (?, 'Series', ?, 'tv', ?, ?, 1, '2026-07-01')`, id, name, "/M/TV/"+folder, year)
	}
	season := func(series, folder string, season, from, to int) {
		sid := fmt.Sprintf("%s-s%d", series, season)
		exec(`INSERT INTO item (id, type, name, library_id, parent_id, series_id, index_number, is_folder, date_created)
			VALUES (?, 'Season', ?, 'tv', ?, ?, ?, 1, '2026-07-01') ON CONFLICT DO NOTHING`, sid, fmt.Sprintf("Season %d", season), series, series, season)
		for n := from; n <= to; n++ {
			exec(`INSERT INTO item (id, type, name, overview, library_id, parent_id, season_id, series_id, parent_index_number, index_number, path, is_folder, date_created)
				VALUES (?, 'Episode', 'x', 'borrowed', 'tv', ?, ?, ?, ?, ?, ?, 0, '2026-07-02')`,
				fmt.Sprintf("%s/%d/%d", folder, season, n), sid, sid, series, season, n,
				fmt.Sprintf("/M/TV/%s/Season %d/%s - %dx%02d - Title %d.mkv", folder, season, folder, season, n, n))
		}
	}
	show("matter", "Night Matter", "Night", 2024) // matched as the folder it took in
	season("matter", "Night", 1, 1, 4)
	season("matter", "Night", 2, 1, 3)
	season("matter", "Night Matter", 1, 1, 3)
	show("old", "Night Matter", "Night Matter (2015)", 2015)
	season("old", "Night Matter (2015)", 1, 1, 3)
	season("old", "Night Matter (2015)", 2, 1, 3)
	season("old", "Night Matter", 2, 1, 2)
	// These stay whole: a second copy, and a season in a folder of its own.
	show("copy", "Only", "Only", 2012)
	season("copy", "Only", 1, 1, 3)
	season("copy", "Only (The Longer Title)", 1, 1, 3)
	show("part", "River", "River", 2012)
	season("part", "River", 1, 1, 3)
	season("part", "River Again", 2, 1, 3)

	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	made, err := splitNamedOnFolders(db, quiet)
	if err != nil || made != 1 {
		t.Fatalf("made %d, %v", made, err)
	}
	if moved, err := returnToFolders(db, quiet); err != nil || moved != 2 {
		t.Fatalf("returned %d, %v", moved, err)
	}
	of := func(episode string) (series, name, path string) {
		db.QueryRow(`SELECT s.id, s.name, s.path FROM item e JOIN item s ON s.id = e.series_id WHERE e.id = ?`, episode).Scan(&series, &name, &path)
		return
	}
	if id, name, path := of("Night/1/1"); id == "matter" || name != "Night" || path != "/M/TV/Night" {
		t.Errorf("Night: %s %s %s", id, name, path)
	}
	for _, e := range []string{"Night Matter/1/1", "Night Matter/2/1"} {
		if id, _, path := of(e); id != "matter" || path != "/M/TV/Night Matter" {
			t.Errorf("%s: %s %s", e, id, path)
		}
	}
	if id, _, _ := of("Night Matter (2015)/2/1"); id != "old" {
		t.Errorf("the 2015 show lost its own: %s", id)
	}
	var stray, borrowed, homeless int
	db.QueryRow(`SELECT count(*) FROM item WHERE type = 'Season' AND NOT EXISTS (SELECT 1 FROM item e WHERE e.parent_id = item.id)`).Scan(&stray)
	db.QueryRow(`SELECT count(*) FROM item WHERE overview = 'borrowed' AND (id LIKE 'Night/%' OR id LIKE 'Night Matter/2/%')`).Scan(&borrowed)
	db.QueryRow(`SELECT count(*) FROM item e JOIN item p ON p.id = e.parent_id WHERE e.type = 'Episode' AND p.series_id <> e.series_id`).Scan(&homeless)
	if stray+borrowed+homeless != 0 {
		t.Errorf("empty seasons %d, borrowed synopses %d, in another show's season %d", stray, borrowed, homeless)
	}
	if again, _ := splitNamedOnFolders(db, quiet); again != 0 {
		t.Error("split twice")
	}
	if again, _ := returnToFolders(db, quiet); again != 0 {
		t.Error("moved twice")
	}
}

func TestRegressionAYearlessFolderIsNotMoreOfTheDatedShow(t *testing.T) {
	s := testScanner(t)
	root := t.TempDir()
	dated, plain := filepath.Join(root, "Night Matter (2015)"), filepath.Join(root, "Night Matter")
	os.MkdirAll(dated, 0o755)
	os.MkdirAll(plain, 0o755)
	s.Store.DB.Exec(`INSERT INTO item (id, type, name, library_id, path, production_year, is_folder) VALUES ('old', 'Series', 'Night Matter', 'tv', ?, 2015, 1)`, dated)
	find := func() string {
		tx, _ := s.Store.DB.Begin()
		defer tx.Commit()
		id, err := ensureSeries(tx, "tv", Layout{Series: "Night Matter", SeriesPath: plain})
		if err != nil {
			t.Fatal(err)
		}
		return id
	}
	first := find()
	if first == "old" || first != find() {
		t.Fatalf("filed under %q", first)
	}
	// A folder that was renamed is still the same show.
	s.Store.DB.Exec(`DELETE FROM item WHERE id = ?`, first)
	os.Remove(dated)
	if got := find(); got != "old" {
		t.Fatalf("a renamed folder made a second show: %q", got)
	}
}
