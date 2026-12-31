package store

import (
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
)

// refuse makes every later write of this kind to a table fail for one item, the way
// a full disk or a busy database does in the middle of a job.
func refuse(t *testing.T, s *Store, verb, table, when string) {
	t.Helper()
	if _, err := s.DB.Exec(`CREATE TRIGGER refuse BEFORE ` + verb + ` ON ` + table + ` WHEN ` + when +
		` BEGIN SELECT RAISE(ABORT, 'the disk is full'); END`); err != nil {
		t.Fatal(err)
	}
}

func count(t *testing.T, s *Store, query string) int {
	t.Helper()
	var n int
	if err := s.DB.QueryRow(query).Scan(&n); err != nil {
		t.Fatal(err)
	}
	return n
}

func TestRegressionACollectionIsNotDeletedWhenItsMergeFails(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('from', 'BoxSet', 'A', 1), ('into', 'BoxSet', 'A', 1),
		('f', 'Movie', 'F', 0)`)
	s.AddLinks("from", []string{"f"})
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('from', 'tmdb_collection', '7')`)
	refuse(t, s, "INSERT", "item_value", "NEW.item_id = 'into'")
	if _, err := s.MergeCollection("from", "into"); err == nil {
		t.Fatal("a merge that failed must say so")
	}
	if count(t, s, `SELECT count(*) FROM item WHERE id = 'from'`) != 1 {
		t.Error("the collection was deleted though its series was not carried over")
	}
}

func TestRegressionASeasonIsMarkedWholeOrNotAtAll(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, parent_id) VALUES ('s', 'Season', 'S', 1, NULL),
		('e1', 'Episode', 'E1', 0, 's'), ('e2', 'Episode', 'E2', 0, 's')`)
	refuse(t, s, "INSERT", "user_data", "NEW.item_id = 'e2'")
	if err := s.SetPlayed("s", true); err == nil {
		t.Fatal("a mark that failed must say so")
	}
	if n := count(t, s, `SELECT count(*) FROM user_data WHERE played = 1`); n != 0 {
		t.Errorf("%d rows stayed marked after the mark failed", n)
	}
}

func TestACollectionHoldingAShowAndItsSeasonCountsOneViewing(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, parent_id, series_id) VALUES ('c', 'BoxSet', 'C', 1, NULL, NULL),
		('show', 'Series', 'Show', 1, NULL, NULL), ('s', 'Season', 'S', 1, 'show', 'show'), ('e', 'Episode', 'E', 0, 's', 'show')`)
	s.AddLinks("c", []string{"show", "s"})
	if err := s.SetPlayed("c", true); err != nil {
		t.Fatal(err)
	}
	if n := count(t, s, `SELECT play_count FROM user_data WHERE item_id = 'e'`); n != 1 {
		t.Errorf("one viewing was counted as %d", n)
	}
}

func TestRegressionASplitShowStaysWhenItsCollectionCannotBeUpdated(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, library_id, is_folder, date_created) VALUES
		('old', 'Series', 'Show', 'lib', 1, '2026-01-01'), ('new', 'Series', 'Show', 'lib', 1, '2026-02-01'), ('c', 'BoxSet', 'C', NULL, 1, '')`)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('old', 'provider:Tmdb', '1'), ('new', 'provider:Tmdb', '1')`)
	s.AddLinks("c", []string{"new"})
	refuse(t, s, "UPDATE", "link", "OLD.child_id = 'new'")
	if n := s.MergeSplitShows(slog.New(slog.NewTextHandler(io.Discard, nil))); n != 0 {
		t.Errorf("folded %d, want none", n)
	}
	if count(t, s, `SELECT count(*) FROM item WHERE id = 'new'`) != 1 {
		t.Error("the show was removed while a collection still pointed at it")
	}
}

// A loop over rows ends the same way whether they ran out or the read failed. Whatever
// deletes, moves or files by such a list has to ask which it was.
func TestRegressionEveryReadSaysWhetherItFinished(t *testing.T) {
	loop := regexp.MustCompile(`for (\w+)\.Next\(\)`)
	returnsError := regexp.MustCompile(`error\)? \{$`)
	// These return no error, and delete or move by what they read.
	alsoChecked := []string{"func SweepOrphanArt(", "func unmovable("}
	checked := 0
	err := filepath.WalkDir("..", func(path string, d os.DirEntry, err error) error {
		if err != nil || d.IsDir() || !strings.HasSuffix(path, ".go") || strings.HasSuffix(path, "_test.go") {
			return err
		}
		text, err := os.ReadFile(path)
		if err != nil {
			return err
		}
		for _, function := range strings.Split(string(text), "\nfunc ")[1:] {
			function = "func " + function
			if end := strings.Index(function, "\n}"); end >= 0 {
				function = function[:end]
			}
			signature, _, _ := strings.Cut(function, "\n")
			must := returnsError.MatchString(signature)
			for _, name := range alsoChecked {
				must = must || strings.HasPrefix(signature, name)
			}
			if !must {
				continue
			}
			loops, asked := len(loop.FindAllString(function, -1)), 0
			for _, name := range uniqueRows(loop, function) {
				asked += strings.Count(function, name+".Err()")
			}
			checked += loops
			if asked < loops {
				t.Errorf("%s: %s reads %d lists and asks %d of them whether they were whole", path, signature, loops, asked)
			}
		}
		return nil
	})
	if err != nil {
		t.Fatal(err)
	}
	if checked < 50 {
		t.Fatalf("only %d reads were looked at", checked)
	}
}

func uniqueRows(loop *regexp.Regexp, function string) []string {
	seen := map[string]bool{}
	var names []string
	for _, m := range loop.FindAllStringSubmatch(function, -1) {
		if !seen[m[1]] {
			seen[m[1]] = true
			names = append(names, m[1])
		}
	}
	return names
}
