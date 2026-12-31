package store

import (
	"database/sql"
	"fmt"
	"path/filepath"
	"testing"
)

const hour = int64(36_000_000_000)

func smallerRooms(t *testing.T) (*Store, LibraryRooms) {
	t.Helper()
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('viewTV', 'CollectionFolder', 'TV', 1), ('viewRoom', 'CollectionFolder', 'Room', 1)`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('viewTV', 'fTV'), ('viewRoom', 'fRoom')`,
		`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('done', 'Series', 'Done', 1, 'fTV'), ('big', 'Series', 'Big', 1, 'fTV'),
			('small', 'Series', 'Small', 1, 'fTV'), ('new', 'Series', 'New', 1, 'fTV'), ('secret', 'Series', 'Secret', 1, 'fRoom')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	s.SetMeta(MetaPrivateLibraries, "viewRoom")
	rooms, err := s.LibraryRooms()
	if err != nil {
		t.Fatal(err)
	}
	return s, rooms
}

func episodes(t *testing.T, s *Store, show, folder, codec string, height int, bytes int64, count int) {
	t.Helper()
	for n := 1; n <= count; n++ {
		id := fmt.Sprintf("%s%d", show, n)
		if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id, series_id, parent_index_number, index_number, size, runtime_ticks, path)
			VALUES (?, 'Episode', ?, 0, ?, ?, 1, ?, ?, ?, ?)`, id, "Episode of "+show, folder, show, n, bytes, hour, "/tv/"+id+".mkv"); err != nil {
			t.Fatal(err)
		}
		if _, err := s.DB.Exec(`INSERT INTO stream (item_id, idx, type, codec, height) VALUES (?, 0, 'Video', ?, ?)`, id, codec, height); err != nil {
			t.Fatal(err)
		}
	}
}

func TestWhatWasFreedAndWhatWouldFreeTheMostNext(t *testing.T) {
	s, rooms := smallerRooms(t)
	episodes(t, s, "done", "fTV", "hevc", 1080, 400, 5)
	episodes(t, s, "big", "fTV", "h264", 1080, 2000, 3)
	episodes(t, s, "small", "fTV", "hevc", 1080, 500, 3) // nearly what the others came out at
	episodes(t, s, "new", "fTV", "av1", 1080, 2000, 3)
	episodes(t, s, "secret", "fRoom", "h264", 1080, 9000, 2)
	for n := 1; n <= 5; n++ {
		if err := NoteReplaced(s.DB, fmt.Sprintf("done%d", n), 1000, 400); err != nil {
			t.Fatal(err)
		}
	}
	got, err := s.MadeSmaller(false, rooms)
	if err != nil || got.Freed != 3000 || got.Videos != 5 || len(got.Made) != 5 {
		t.Fatalf("freed: %+v %v", got, err)
	}
	if one := got.Made[1]; one.ID != "done2" || one.Show != "Done" || one.Episode != 2 || one.Was != 1000 || one.Now != 400 || one.Library != "viewTV" || one.Seconds != 3600 {
		t.Errorf("a video made smaller: %+v", one)
	}
	// 400 an hour is what the others need, but none lost more than three fifths of itself.
	if len(got.Next) != 1 || got.Next[0].ID != "big" || got.Next[0].Files != 3 || got.Next[0].Frees != 3600 || got.Next[0].Bytes != 6000 {
		t.Errorf("next: %+v", got.Next)
	}
	room, err := s.MadeSmaller(true, rooms)
	if err != nil || room.Videos != 0 || len(room.Made)+len(room.Next) != 0 {
		t.Errorf("the private room has made nothing smaller, and is not judged by the other: %+v %v", room, err)
	}
	// Four are too few to go by.
	s.DB.Exec(`DELETE FROM made_smaller WHERE item_id = 'done5'`)
	if got, _ := s.MadeSmaller(false, rooms); len(got.Next) != 0 || got.Videos != 4 {
		t.Errorf("judged by four: %+v", got)
	}
}

func TestTheRoomsVideosMadeSmallerAreTheRoomsOwn(t *testing.T) {
	s, rooms := smallerRooms(t)
	episodes(t, s, "secret", "fRoom", "h264", 1080, 400, 2)
	NoteReplaced(s.DB, "secret1", 1000, 400)
	if got, err := s.MadeSmaller(false, rooms); err != nil || got.Freed != 0 || got.Videos != 0 || len(got.Made) != 0 {
		t.Errorf("told in the main room: %+v %v", got, err)
	}
	if got, _ := s.MadeSmaller(true, rooms); got.Freed != 600 || len(got.Made) != 1 {
		t.Errorf("in its own: %+v", got)
	}
	// A private file under a show the main library has too: neither room names it but by its own.
	episodes(t, s, "done", "fTV", "hevc", 1080, 400, 1)
	episodes(t, s, "big", "fRoom", "h264", 1080, 400, 1)
	NoteReplaced(s.DB, "done1", 1000, 400)
	NoteReplaced(s.DB, "big1", 1000, 400)
	if got, _ := s.MadeSmaller(false, rooms); len(got.Made) != 1 || got.Made[0].ID != "done1" {
		t.Errorf("a private file told by its show's library: %+v", got.Made)
	}
}

func TestOnlyWhatIsSmallerCounts(t *testing.T) {
	s, _ := smallerRooms(t)
	episodes(t, s, "big", "fTV", "h264", 1080, 1000, 1)
	row := func() string {
		var got string
		s.DB.QueryRow(`SELECT was_bytes || ' ' || now_bytes FROM made_smaller WHERE item_id = 'big1'`).Scan(&got)
		return got
	}
	for _, c := range []struct {
		was, now int64
		want     string
	}{
		{1000, 970, ""}, // a remux
		{0, 400, ""},    // not known what it was
		{1000, 400, "1000 400"},
		{400, 300, "1000 300"}, // twice: what it was at first
		{300, 1000, ""},        // the original is back
		{1000, 3000, ""},       // a better release
	} {
		if err := NoteReplaced(s.DB, "big1", c.was, c.now); err != nil {
			t.Fatal(err)
		}
		if got := row(); got != c.want {
			t.Errorf("%d to %d: %q, want %q", c.was, c.now, got, c.want)
		}
	}
	// What was freed stays freed when the title goes.
	NoteReplaced(s.DB, "big1", 1000, 400)
	Forget(s.DB, "big1")
	s.DB.Exec(`DELETE FROM item WHERE id = 'big1'`)
	if row() != "1000 400" {
		t.Error("forgotten with the title")
	}
}

// The table made on the 30th of December had no size, and nobody makes it again.
func TestRegressionTheFirstGoneFilesTableIsGivenTheSize(t *testing.T) {
	db, err := sql.Open("sqlite", filepath.Join(t.TempDir(), "old.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	db.SetMaxOpenConns(1)
	for _, q := range []string{
		`CREATE TABLE item (id TEXT, type TEXT, is_folder INTEGER, library_id TEXT, path TEXT, series_id TEXT, series_name TEXT,
			parent_index_number INTEGER, index_number INTEGER, extra_type TEXT, runtime_ticks INTEGER, date_created TEXT, size INTEGER)`,
		`CREATE TABLE gone_file (id TEXT PRIMARY KEY, type TEXT NOT NULL, library_id TEXT NOT NULL, path TEXT NOT NULL, series_id TEXT, series_name TEXT,
			season INTEGER, episode INTEGER, extra_type TEXT, runtime_ticks INTEGER, date_created TEXT, gone_at TEXT NOT NULL)`,
		`CREATE TRIGGER gone_file_note BEFORE DELETE ON item BEGIN SELECT 1; END`,
	} {
		if _, err := db.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	for range 2 { // each start
		if err := ensureGoneFiles(db); err != nil {
			t.Fatal(err)
		}
	}
	db.Exec(`INSERT INTO item VALUES ('a', 'Movie', 0, 'lib', '/a.mkv', '', '', 0, 0, NULL, 5, '', 1234)`)
	if _, err := db.Exec(`DELETE FROM item`); err != nil {
		t.Fatal(err)
	}
	var size int
	if db.QueryRow(`SELECT size FROM gone_file WHERE id = 'a'`).Scan(&size); size != 1234 {
		t.Errorf("kept %d", size)
	}
}
