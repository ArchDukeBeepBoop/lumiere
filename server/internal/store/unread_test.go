package store

import (
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"
)

// thrownAway are the reads whose failure changes nothing that is kept, each with the reason.
var thrownAway = map[string]string{
	"api/artwork_store.go: SELECT path FROM image":          "the file it replaces then stays on the disk",
	"api/collection_auto.go: SELECT v.value FROM link":      "no series is found",
	"api/subtitles.go: SELECT value FROM item_value":        "subtitles are looked for by name",
	"media/musiccovers.go: SELECT count(*) FROM item a":     "the covers wait for the next look",
	"scanner/music.go: SELECT EXISTS (SELECT 1 FROM lib":    "the music waits for the next scan",
	"store/collections.go: SELECT parent_id, COALESCE(lib":  "a collection with no home is given one at the next start",
	"api/collection_anilist_http.go: SELECT count(*)":       "a count to show",
	"api/collection_auto.go: SELECT name FROM item":         "no name finds no series",
	"api/smart_ideas_room.go: SELECT name FROM item":        "a suggestion's label",
	"media/framecheck.go: SELECT value FROM item_value":     "the frame is tried once more",
	"metadata/credits.go: SELECT count(*) FROM image":       "a photo is fetched once more",
	"metadata/episodegroups.go: SELECT COALESCE(season_id":  "no season, nothing noted",
	"scanner/goneimages.go: SELECT count(*) FROM image":     "none in all is read as a drive unplugged",
	"store/artistphotos.go: SELECT file FROM artist_photo":  "the photo is looked up once more",
	"store/cachemove.go: SELECT count(*) FROM image":        "starts at -1: the old folder stays",
	"store/collection_auto.go: SELECT name FROM item":       "a name for the log",
	"store/franchisenames.go: SELECT COALESCE(path, '')":    "the name it has stays",
	"store/shows.go: SELECT type, COALESCE(path, '')":       "no folder, no extras listed",
	"store/shows.go: SELECT count(*) FROM item WHERE type":  "the same",
	"store/witness.go: SELECT count(*) FROM item WHERE is_": "an empty library is not recorded",
}

// regression: a count, a setting or a date that could not be read was taken for none, zero or
// never, and what was kept by it was replaced: averages, limits, names, the change feed's place.
func TestRegressionAReadThatFailedIsNotThrownAway(t *testing.T) {
	bare := regexp.MustCompile(`(?m)^\s*[\w.]*QueryRow\(\s*\x60\s*([^\x60]{12,60})`)
	seen := map[string]bool{}
	files, _ := filepath.Glob("../*/*.go")
	if len(files) < 200 {
		t.Fatalf("only %d files looked at", len(files))
	}
	for _, path := range files {
		if strings.HasSuffix(path, "_test.go") {
			continue
		}
		raw, err := os.ReadFile(path)
		if err != nil {
			t.Fatal(err)
		}
		for _, m := range bare.FindAllStringSubmatch(string(raw), -1) {
			name, known := strings.TrimPrefix(path, "../")+": "+strings.Join(strings.Fields(m[1]), " "), false
			for allowed := range thrownAway {
				if strings.HasPrefix(name, allowed) {
					known, seen[allowed] = true, true
				}
			}
			if !known {
				t.Errorf("%s … its failure is thrown away: handle it, or list it here with the reason", name)
			}
		}
	}
	for allowed := range thrownAway {
		if !seen[allowed] {
			t.Errorf("%s is listed and no longer there", allowed)
		}
	}
}

func TestRegressionWhatIsKeptStaysWhenItCannotBeRead(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder) VALUES ('f', 'Movie', 'F', 0)`)
	at := time.Date(2026, 12, 1, 0, 0, 0, 0, time.UTC)
	if err := s.SaveStanding(Standing{Item: "f", Source: "tmdb", Trending: 30}, at); err != nil {
		t.Fatal(err)
	}
	// The month's average, unreadable: a year of days is not started again for it.
	must(t, s, `UPDATE standing SET month = 'x', year = 5`)
	if s.SaveStanding(Standing{Item: "f", Source: "tmdb", Trending: 90}, at) == nil || number(t, s, `SELECT year FROM standing`) != 5 {
		t.Error("the averages were started again")
	}

	// The counts of the last backup, unreadable: the check does not say all is well.
	must(t, s, `CREATE TABLE plain (key TEXT PRIMARY KEY, value)`, `INSERT INTO plain SELECT key, value FROM meta`,
		`DROP TABLE meta`, `ALTER TABLE plain RENAME TO meta`, `INSERT OR REPLACE INTO meta VALUES ('`+metaDriftCounts+`', NULL)`)
	if _, err := s.CheckDrift(); err == nil {
		t.Error("the counts to compare with were replaced")
	}

	since, err := s.LatestChange()
	if err != nil || since == 0 {
		t.Fatal(since, err)
	}
	must(t, s, `ALTER TABLE meta RENAME TO away`)
	if c, err := s.ChangesSince(since, 10); err == nil {
		t.Errorf("the apps are told %+v, and read the whole library again", c)
	}
	if _, err := s.CheckDrift(); err == nil {
		t.Error("the check says there is nothing to warn of")
	}
	if _, err := s.FranchiseNaming(); err == nil {
		t.Error("the collections would be named another way")
	}
	if err := s.AddLibraryFolder("f", "/x"); err != ErrNoItem {
		t.Errorf("a library that is not there: %v", err)
	}
	must(t, s, `ALTER TABLE library_folder RENAME TO away2`, `UPDATE item SET type = 'CollectionFolder'`)
	if s.AddLibraryFolder("f", "/x") == nil {
		t.Error("whether the folder is another library's was not known, and it was added")
	}
}

// A show cannot be ticked when what is watched under it cannot be read: each episode would
// count as watched once more, today.
func TestRegressionATickWaitsForWhatWasWatched(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO item (id, type, name, is_folder, parent_id) VALUES ('s', 'Season', 'S', 1, NULL), ('e', 'Episode', 'E', 0, 's')`,
		`ALTER TABLE user_data RENAME TO away`)
	if ids, err := s.markedWith("s", true); err == nil {
		t.Errorf("it would mark %v", ids)
	}
}
