package scanner

import (
	"errors"
	"io"
	"log/slog"
	"testing"
	"time"
)

func TestTheStartupRepairRunsOncePerVersion(t *testing.T) {
	s := testScanner(t)
	s.Store.DB.Exec(`INSERT INTO item (id, type, name, library_id, is_folder) VALUES ('show', 'Series', 'S', 'lib', 1)`)
	s.Store.DB.Exec(`INSERT INTO item (id, type, name, series_id, parent_id, index_number, is_folder) VALUES ('e1', 'Episode', '1', 'show', 'show', 1, 0)`)
	defer func(was time.Duration) { busyPause = was }(busyPause)
	busyPause = 20 * time.Millisecond
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	RepairIfNew(s.Store, quiet)
	// Generous: the pass runs in the background, and during a ship the Mac
	// build and the other suites share the machine with it.
	deadline := time.Now().Add(60 * time.Second)
	for time.Now().Before(deadline) {
		if v, _ := s.Store.Meta(metaRepairVersion); v != "" {
			break
		}
		time.Sleep(20 * time.Millisecond)
	}
	var season string
	s.Store.DB.QueryRow(`SELECT COALESCE(season_id, '') FROM item WHERE id = 'e1'`).Scan(&season)
	if season == "" {
		t.Fatal("the startup repair did not seat the episode")
	}
	if at, _ := s.Store.Meta("repaired_at"); at == "" {
		t.Error("the app was not told to re-read")
	}
}

// regression: the startup repair met another writer, was refused with
// "database is locked", and was dropped (2026-12-24, stopped a ship).
func TestRegressionAPassRefusedByAnotherWriterRunsAgain(t *testing.T) {
	s := testScanner(t)
	defer func(was time.Duration) { busyPause = was }(busyPause)
	busyPause = time.Millisecond
	s.Store.DB.Exec(`INSERT INTO item (id, type, name) VALUES ('a', 'Movie', 'A')`)
	runs := 0
	err := whenFree(func() error {
		runs++
		tx, err := s.Store.DB.Begin()
		if err != nil {
			return err
		}
		defer tx.Rollback()
		var name string
		tx.QueryRow(`SELECT name FROM item WHERE id = 'a'`).Scan(&name)
		if runs == 1 { // the other writer, between the read and the write
			if _, err := s.Store.DB.Exec(`UPDATE item SET name = 'B' WHERE id = 'a'`); err != nil {
				t.Fatal(err)
			}
		}
		if _, err := tx.Exec(`UPDATE item SET name = 'C' WHERE id = 'a'`); err != nil {
			return err
		}
		return tx.Commit()
	})
	if err != nil || runs != 2 {
		t.Fatalf("ran %d times, error %v", runs, err)
	}
	other := errors.New("no such table")
	runs = 0
	if err := whenFree(func() error { runs++; return other }); err != other || runs != 1 {
		t.Errorf("a failure that is not a busy database ran %d times: %v", runs, err)
	}
}
