package scanner

import (
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
)

var quiet = slog.New(slog.NewTextHandler(io.Discard, nil))

// lock takes away the right to look at a file or a folder, which is what a drive that is
// just coming back looks like, until the test ends or opens it again.
func lock(t *testing.T, path string) (open func()) {
	t.Helper()
	info, err := os.Stat(path)
	if err != nil {
		t.Fatal(err)
	}
	if err := os.Chmod(path, 0); err != nil {
		t.Fatal(err)
	}
	open = func() { os.Chmod(path, info.Mode().Perm()) }
	t.Cleanup(open)
	return open
}

func scan(t *testing.T, s *Scanner, library, root string) Result {
	t.Helper()
	result, err := s.ScanLibrary(library, root, nil)
	if err != nil {
		t.Fatal(err)
	}
	return result
}

func count(t *testing.T, s *Scanner, query string, args ...any) (n int) {
	t.Helper()
	if err := s.Store.DB.QueryRow(query, args...).Scan(&n); err != nil {
		t.Fatal(err)
	}
	return n
}

func run(t *testing.T, s *Scanner, statements ...string) {
	t.Helper()
	for _, q := range statements {
		if _, err := s.Store.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
}

func fourShows(t *testing.T) string {
	return makeTree(t, "One/Season 1/One - 1x01.mkv", "Two/Season 1/Two - 1x01.mkv",
		"Three/Season 1/Three - 1x01.mkv", "Four/Season 1/Four - 1x01.mkv")
}

func TestRegressionAFolderThatCannotBeReadKeepsItsFiles(t *testing.T) {
	for _, pass := range []bool{false, true} {
		s := testScanner(t)
		root := fourShows(t)
		scan(t, s, "lib", root)
		run(t, s, `INSERT INTO image (item_id, kind, path, tag) SELECT id, 'Primary', '/x.jpg', 't' FROM item WHERE type = 'Episode'`)

		open := lock(t, filepath.Join(root, "Two"))
		var removed, missing int
		if pass {
			s.BeginPass()
			scan(t, s, "lib", root)
			_, removed, missing = s.FinishPass()
		} else {
			result := scan(t, s, "lib", root)
			removed, missing = result.Removed, result.Missing
		}
		if removed != 0 || missing != 1 {
			t.Errorf("pass %v: removed %d, missing %d, want 0 and 1", pass, removed, missing)
		}
		if n := count(t, s, `SELECT count(*) FROM item i JOIN image g ON g.item_id = i.id WHERE i.type = 'Episode'`); n != 4 {
			t.Errorf("pass %v: %d episodes with their pictures, want 4", pass, n)
		}
		open()

		// Really gone, and a file too small to be a video, still leave.
		if err := os.Remove(filepath.Join(root, "Two/Season 1/Two - 1x01.mkv")); err != nil {
			t.Fatal(err)
		}
		if result := scan(t, s, "lib", root); result.Removed != 1 {
			t.Errorf("pass %v: a deleted file: removed %d, want 1", pass, result.Removed)
		}
		if err := os.Truncate(filepath.Join(root, "One/Season 1/One - 1x01.mkv"), 10); err != nil {
			t.Fatal(err)
		}
		if result := scan(t, s, "lib", root); result.Removed != 1 {
			t.Errorf("pass %v: a stub: removed %d, want 1", pass, result.Removed)
		}
	}
}

func TestRegressionAMovedFileKnowsItsNewSeason(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Show/Season 1/Episode 05.mkv", "Show/Season 1/Episode 01.mkv", "Show/Season 1/Episode 02.mkv",
		"Other/Season 2/Episode 01.mkv")
	s.FFprobe = newFakeProbe(t, twoMinutes).tool
	scan(t, s, "lib", root)
	run(t, s, `UPDATE item SET series_name = 'Show' WHERE path LIKE '%Season 1%'`)
	from, to := filepath.Join(root, "Show/Season 1/Episode 05.mkv"), filepath.Join(root, "Other/Season 2/Episode 05.mkv")
	if err := os.Rename(from, to); err != nil {
		t.Fatal(err)
	}
	if result := scan(t, s, "lib", root); result.Moved != 1 {
		t.Fatalf("moved %d, want 1", result.Moved)
	}
	var id, season, series string
	if err := s.Store.DB.QueryRow(`SELECT e.id, s.index_number || ' of ' || p.name, COALESCE(e.series_name, '') FROM item e
		JOIN item s ON s.id = e.season_id JOIN item p ON p.id = s.parent_id WHERE e.path = ?`, to).Scan(&id, &season, &series); err != nil {
		t.Fatal(err)
	}
	if season != "2 of Other" || series != "Other" {
		t.Errorf("filed under season %q with the show's name %q", season, series)
	}
	if id != ItemID(from) {
		t.Error("the moved file did not keep its id")
	}
	if n := count(t, s, `SELECT (SELECT count(*) FROM chapter WHERE item_id = ?1) + (SELECT count(*) FROM item_value WHERE item_id = ?1)`, ItemID(to)); n != 0 {
		t.Errorf("%d rows left behind by the row that was dropped", n)
	}
}

func TestRegressionAFileThatCouldNotBeReadIsReadLater(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Film (2001)/Film (2001).mkv")
	path := filepath.Join(root, "Film (2001)/Film (2001).mkv")
	probe := newFakeProbe(t, twoMinutes)
	s.FFprobe = probe.tool
	open := lock(t, path)
	scan(t, s, "lib", root)
	read := `SELECT COALESCE(max(runtime_ticks), 0) / 10000000 FROM item WHERE type = 'Movie'`
	marked := `SELECT count(*) FROM item_value WHERE kind = 'chapters:read'`
	if n := count(t, s, marked); n != 0 {
		t.Error("the chapters of a file nobody could read were marked as read")
	}
	scan(t, s, "lib", root) // still out of reach
	open()
	scan(t, s, "lib", root)
	if n := count(t, s, read); n != 120 {
		t.Errorf("length = %d s once the file could be read, want 120", n)
	}
	if count(t, s, marked) != 1 || count(t, s, `SELECT count(*) FROM chapter`) != 1 {
		t.Error("the chapters were not read with it")
	}
	asked := probe.times()
	scan(t, s, "lib", root)
	if probe.times() != asked {
		t.Error("a file that has been read was read again")
	}
}

func TestAFileWithNoVideoInItIsAskedOnce(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Film (2001)/Film (2001).mkv")
	probe := newFakeProbe(t, "")
	s.FFprobe = probe.tool
	scan(t, s, "lib", root)
	scan(t, s, "lib", root)
	asked := probe.times()
	scan(t, s, "lib", root)
	if probe.times() != asked {
		t.Error("a broken file is read again at every scan")
	}
	// Until it changes, by its date alone: a download fills a file of the full size.
	path := filepath.Join(root, "Film (2001)/Film (2001).mkv")
	probe.says(t, twoMinutes)
	later := time.Now().Add(time.Minute)
	if err := os.Chtimes(path, later, later); err != nil {
		t.Fatal(err)
	}
	scan(t, s, "lib", root)
	if n := count(t, s, `SELECT COALESCE(max(runtime_ticks), 0) / 10000000 FROM item WHERE type = 'Movie'`); n != 120 {
		t.Errorf("length = %d s after the file was mended, want 120", n)
	}
}

func TestRegressionAReplacedFileOutOfReachKeepsItsReading(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Film (2001)/Film (2001).mkv")
	path := filepath.Join(root, "Film (2001)/Film (2001).mkv")
	probe := newFakeProbe(t, twoMinutes)
	s.FFprobe = probe.tool
	scan(t, s, "lib", root)
	run(t, s, `INSERT INTO item_value (item_id, kind, value) SELECT id, 'streams:failed', '5:5' FROM item WHERE type = 'Movie'`,
		`INSERT INTO mkv_segment (item_id, uid, read_at) SELECT id, 'old', 'x' FROM item WHERE type = 'Movie'`)

	if err := os.WriteFile(path, make([]byte, 3<<20), 0o644); err != nil {
		t.Fatal(err)
	}
	probe.says(t, strings.Replace(twoMinutes, "120.0", "240.0", 1))
	open := lock(t, path)
	scan(t, s, "lib", root)
	length := `SELECT COALESCE(max(runtime_ticks), 0) / 10000000 FROM item WHERE type = 'Movie'`
	if n := count(t, s, length); n != 120 {
		t.Errorf("length = %d s while the new copy cannot be read, want the 120 it had", n)
	}
	open()
	scan(t, s, "lib", root)
	if n := count(t, s, length); n != 240 {
		t.Errorf("length = %d s, want the new copy's 240", n)
	}
	if n := count(t, s, `SELECT (SELECT count(*) FROM item_value WHERE kind = 'streams:failed') + (SELECT count(*) FROM mkv_segment)`); n != 0 {
		t.Error("what was read from the old copy still stands for the new one")
	}
}

func TestRegressionTracksOutOfReachAreNotTakenForNone(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "Film (2001)/Film (2001).mkv")
	path := filepath.Join(root, "Film (2001)/Film (2001).mkv")
	scan(t, s, "lib", root)
	// What the old rule left on a file its disk was asleep for.
	run(t, s, `INSERT INTO item_value (item_id, kind, value) SELECT id, 'streams:failed', '1' FROM item WHERE type = 'Movie'`)
	probe := newFakeProbe(t, twoMinutes)
	open := lock(t, path)
	if fillStreams(s.Store, probe.tool, 50) != 0 {
		t.Fatal("a file nobody can read gave tracks")
	}
	if _, err := IndexSegments(s.Store, 50, quiet); err != nil {
		t.Fatal(err)
	}
	if n := count(t, s, `SELECT count(*) FROM mkv_segment`); n != 0 {
		t.Error("the header of a file nobody could read was recorded as empty")
	}
	open()
	if fillStreams(s.Store, probe.tool, 50) != 1 {
		t.Error("its tracks were not read once it could be")
	}
	if n, _ := IndexSegments(s.Store, 50, quiet); n != 1 {
		t.Error("its header was not read once it could be")
	}
}

func TestRegressionMusicOutOfReachIsNotGone(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "A/1.mp3", "B/2.mp3", "C/3.mp3", "D/4.mp3")
	probe := newFakeProbe(t, twoMinutes)
	s.FFprobe = probe.tool
	four := filepath.Join(root, "D/4.mp3")
	open := lock(t, four)
	music := func() MusicResult {
		t.Helper()
		result, err := s.ScanMusic("music", root)
		if err != nil {
			t.Fatal(err)
		}
		return result
	}
	if result := music(); result.Added != 3 {
		t.Errorf("added %d, want 3: a track that cannot be read would be filed by its file's name", result.Added)
	}
	open()
	if result := music(); result.Added != 1 {
		t.Errorf("added %d once it could be read, want 1", result.Added)
	}
	if n := count(t, s, `SELECT count(*) FROM item WHERE type = 'Audio' AND name = 'Song'`); n != 4 {
		t.Errorf("%d of 4 tracks have their own title", n)
	}

	lock(t, filepath.Join(root, "B"))
	if result := music(); result.Removed != 0 {
		t.Errorf("removed %d tracks whose folder could not be read", result.Removed)
	}
}

func TestRegressionTheGenreOfATrackOutOfReachIsReadLater(t *testing.T) {
	s := testScanner(t)
	root := makeTree(t, "A/1.mp3")
	path := filepath.Join(root, "A/1.mp3")
	run(t, s, `INSERT INTO item (id, type, name, library_id, path) VALUES ('t', 'Audio', 'Song', 'music', '`+path+`')`)
	s.FFprobe = newFakeProbe(t, twoMinutes).tool
	open := lock(t, path)
	s.fillMusicGenres("music")
	if n := count(t, s, `SELECT count(*) FROM item_value WHERE kind = 'genre:read'`); n != 0 {
		t.Error("a track nobody could read counts as read")
	}
	open()
	s.fillMusicGenres("music")
	if n := count(t, s, `SELECT count(*) FROM item_value WHERE kind = 'genre' AND value = 'Jazz'`); n != 1 {
		t.Error("its genre was never read")
	}
}
