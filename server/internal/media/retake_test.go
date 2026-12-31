package media

import (
	"database/sql"
	"errors"
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"testing"
)

func retakeDB(t *testing.T) *sql.DB {
	db := artDB(t)
	for _, q := range []string{
		`CREATE TABLE item_value (item_id TEXT, kind TEXT, value TEXT, PRIMARY KEY (item_id, kind, value))`,
		`ALTER TABLE item ADD COLUMN parent_id TEXT`,
		`ALTER TABLE item ADD COLUMN parent_index_number INTEGER`,
		`ALTER TABLE item ADD COLUMN index_number INTEGER`,
	} {
		if _, err := db.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	return db
}

func value(db *sql.DB, id, kind string) (v string) {
	db.QueryRow(`SELECT value FROM item_value WHERE item_id = ? AND kind = ?`, id, kind).Scan(&v)
	return v
}

func TestALostFrameIsTakenAgainIntoItsPlace(t *testing.T) {
	realFrame := extractFrame
	defer func() { extractFrame = realFrame }()
	works := true
	extractFrame = func(_, _ string, _ float64, out string) error {
		os.WriteFile(out, []byte("half"), 0o644)
		if !works {
			return errors.New("no frame in it")
		}
		return os.WriteFile(out, []byte("whole"), 0o644)
	}
	db, dir := retakeDB(t), t.TempDir()
	video := filepath.Join(dir, "a.mkv")
	os.WriteFile(video, []byte("film"), 0o644)
	db.Exec(`INSERT INTO item (id, type, path, is_folder) VALUES ('a', 'Video', ?, 0), ('b', 'Video', '/Volumes/Not Attached/b.mkv', 0)`, video)
	out := filepath.Join(dir, "frames", "a.jpg")

	if err := RetakeFrame(db, "ffmpeg", "a", out); err != nil {
		t.Fatal(err)
	}
	if got, _ := os.ReadFile(out); string(got) != "whole" {
		t.Errorf("holds %q", got)
	}
	// A drive that is not attached says nothing about the file on it.
	if err := RetakeFrame(db, "ffmpeg", "b", out); !errors.Is(err, ErrOutOfReach) || value(db, "b", "frame:failed") != "" {
		t.Errorf("out of reach: %v, marked %q", err, value(db, "b", "frame:failed"))
	}
	works = false
	if err := RetakeFrame(db, "ffmpeg", "a", out); !errors.Is(err, ErrNoFrame) || value(db, "a", "frame:failed") == "" {
		t.Errorf("a file with no frame: %v", err)
	}
	if got, _ := os.ReadFile(out); string(got) != "whole" {
		t.Errorf("a failure left %q in the frame's place", got)
	}
	if left, _ := filepath.Glob(filepath.Join(dir, "frames", "*.part*")); len(left) != 0 {
		t.Errorf("left behind: %v", left)
	}
}

// regression: with the drive unplugged, an album was marked as having no cover for good.
func TestRegressionAnAlbumOutOfReachIsNotWrittenOff(t *testing.T) {
	realCover := extractCover
	defer func() { extractCover = realCover }()
	extractCover = func(_, _, _ string) error { return errors.New("no cover in it") }
	db, dir := retakeDB(t), t.TempDir()
	track := filepath.Join(dir, "Album", "01.mp3")
	os.MkdirAll(filepath.Dir(track), 0o755)
	os.WriteFile(track, []byte("song"), 0o644)
	db.Exec(`INSERT INTO item (id, type, name, path, is_folder) VALUES
		('near', 'MusicAlbum', 'Near', ?, 1), ('far', 'MusicAlbum', 'Far', '/Volumes/Not Attached/Album', 1)`, filepath.Dir(track))
	db.Exec(`INSERT INTO item (id, type, name, path, parent_id, is_folder) VALUES
		('t1', 'Audio', 'One', ?, 'near', 0), ('t2', 'Audio', 'One', '/Volumes/Not Attached/Album/01.mp3', 'far', 0)`, track)
	if _, err := MusicCovers(db, "ffmpeg", t.TempDir(), 10, slog.New(slog.NewTextHandler(io.Discard, nil))); err != nil {
		t.Fatal(err)
	}
	if value(db, "near", "cover:none") == "" {
		t.Error("an album looked through and found bare is asked about once")
	}
	if value(db, "far", "cover:none") != "" {
		t.Error("an album nobody could look at was written off")
	}
	if err := RetakeCover(db, "ffmpeg", "far", filepath.Join(dir, "far.jpg")); !errors.Is(err, ErrOutOfReach) {
		t.Errorf("out of reach: %v", err)
	}
	if err := RetakeCover(db, "ffmpeg", "near", filepath.Join(dir, "near.jpg")); !errors.Is(err, ErrNoFrame) {
		t.Errorf("a track with no cover: %v", err)
	}
}
