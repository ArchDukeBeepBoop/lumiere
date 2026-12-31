package store

import (
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"testing"
)

func TestRelocateCacheMovesFilesAndRepointsRows(t *testing.T) {
	s := testStore(t)
	from := filepath.Join(t.TempDir(), "cache")
	to := filepath.Join(t.TempDir(), "drive", "Lumiere Pictures")
	os.MkdirAll(filepath.Join(from, "images", "frames"), 0o755)
	os.WriteFile(filepath.Join(from, "images", "frames", "a.jpg"), []byte("jpeg"), 0o644)
	os.MkdirAll(filepath.Join(from, "trickplay"), 0o755)
	os.WriteFile(filepath.Join(from, "trickplay", "x.jpg"), []byte("sheet"), 0o644)
	s.DB.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES
		('a', 'Primary', 0, ?, 't'), ('b', 'Primary', 0, '/elsewhere/b.jpg', 't')`, filepath.Join(from, "images", "frames", "a.jpg"))
	log := slog.New(slog.NewTextHandler(io.Discard, nil))

	s.RelocateCache(from, to, t.TempDir(), log)

	var a, b string
	s.DB.QueryRow(`SELECT path FROM image WHERE item_id = 'a'`).Scan(&a)
	s.DB.QueryRow(`SELECT path FROM image WHERE item_id = 'b'`).Scan(&b)
	if a != filepath.Join(to, "images", "frames", "a.jpg") || b != "/elsewhere/b.jpg" {
		t.Fatalf("paths: %q %q", a, b)
	}
	if data, err := os.ReadFile(a); err != nil || string(data) != "jpeg" {
		t.Fatal("the picture is at its new place")
	}
	if _, err := os.Stat(filepath.Join(to, "trickplay", "x.jpg")); err != nil {
		t.Fatal("previews moved too")
	}
	if _, err := os.Stat(from); !os.IsNotExist(err) {
		t.Fatal("the old folder is cleared once nothing names it")
	}
	if s.CacheRoot("x") != to {
		t.Fatal("the new root is remembered")
	}
}

func TestRelocateCacheWaitsForAnUnpluggedDrive(t *testing.T) {
	s := testStore(t)
	s.RelocateCache("/Volumes/Not Plugged In/cache", t.TempDir(), t.TempDir(), slog.New(slog.NewTextHandler(io.Discard, nil)))
	if s.CacheRoot("unchanged") != "unchanged" {
		t.Fatal("a move from a drive that is not there waits; nothing is recorded")
	}
}

// onePicture is a library in its own data folder with one picture in its cache.
func onePicture(t *testing.T) (s *Store, dataDir, cache, picture string) {
	t.Helper()
	dataDir = t.TempDir()
	s, err := Open(dataDir)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	cache = filepath.Join(dataDir, "cache")
	picture = filepath.Join(cache, "images", "metadata", "a-primary.jpg")
	os.MkdirAll(filepath.Dir(picture), 0o700)
	os.WriteFile(picture, []byte("jpeg"), 0o600)
	s.DB.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('a', 'Primary', 0, ?, 't')`, picture)
	s.SetMeta(metaCacheRoot, cache)
	return s, dataDir, cache, picture
}

// regression: a server started on a copy of the library took the original's pictures.
func TestRegressionACopyOfTheLibraryLeavesTheOriginalsPictures(t *testing.T) {
	s, dataDir, cache, picture := onePicture(t)
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	for name, noted := range map[string]bool{"before folders said whose they are": false, "with a note": true} {
		if noted {
			if err := ClaimPictures(cache, dataDir); err != nil {
				t.Fatal(err)
			}
		}
		other := t.TempDir()
		if _, err := s.DB.Exec(`VACUUM INTO ?`, filepath.Join(other, "library.db")); err != nil {
			t.Fatal(err)
		}
		twin, err := Open(other)
		if err != nil {
			t.Fatal(err)
		}
		twin.RelocateCache(twin.CacheRoot(""), filepath.Join(other, "cache"), other, quiet)
		var path string
		twin.DB.QueryRow(`SELECT path FROM image WHERE item_id = 'a'`).Scan(&path)
		twin.Close()
		if data, err := os.ReadFile(picture); err != nil || string(data) != "jpeg" {
			t.Fatalf("%s: the original's picture is gone", name)
		}
		if path != picture {
			t.Errorf("%s: the copy should go on showing the picture where it is, not at %s", name, path)
		}
	}
}

func TestAPictureFolderIsItsOwnServers(t *testing.T) {
	_, dataDir, cache, _ := onePicture(t)
	other := t.TempDir()
	if !OwnsPictures(cache, dataDir) || OwnsPictures(cache, other) {
		t.Error("a folder beside a library is that library's, with no note at all")
	}
	drive := filepath.Join(t.TempDir(), "Pictures")
	if !OwnsPictures(drive, dataDir) {
		t.Error("a folder nobody has used is free")
	}
	if err := ClaimPictures(drive, dataDir); err != nil {
		t.Fatal(err)
	}
	if !OwnsPictures(drive, dataDir) || OwnsPictures(drive, other) {
		t.Error("a folder that says whose it is, is theirs")
	}
	// The data folder it names is gone for good: a Mac set up anew.
	ClaimPictures(drive, filepath.Join(t.TempDir(), "gone"))
	if !OwnsPictures(drive, dataDir) {
		t.Error("nobody's any more")
	}
	// On a drive that is not attached, that is not known.
	ClaimPictures(drive, "/Volumes/Not Plugged In/Lumiere")
	if OwnsPictures(drive, dataDir) {
		t.Error("not known is not ours")
	}
}

// regression: the old folder was removed whole, with whatever had not been copied.
func TestRegressionOnlyWhatWasCopiedIsCleared(t *testing.T) {
	s, dataDir, cache, picture := onePicture(t)
	kept := filepath.Join(t.TempDir(), "elsewhere.jpg")
	os.WriteFile(kept, []byte("jpeg"), 0o600)
	link := filepath.Join(cache, "images", "chosen", "b-primary.jpg")
	os.MkdirAll(filepath.Dir(link), 0o700)
	if err := os.Symlink(kept, link); err != nil {
		t.Skip("no links here")
	}
	s.RelocateCache(cache, filepath.Join(t.TempDir(), "drive"), dataDir, slog.New(slog.NewTextHandler(io.Discard, nil)))
	if _, err := os.Lstat(link); err != nil {
		t.Error("what was not copied stays where it was")
	}
	if _, err := os.Stat(picture); !os.IsNotExist(err) {
		t.Error("what was copied is cleared")
	}
}

// regression: pictures were cleared from the old folder without a look at the new one.
func TestRegressionNothingIsClearedThatIsNotInTheNewFolder(t *testing.T) {
	from, to := t.TempDir(), t.TempDir()
	for _, at := range []string{filepath.Join(from, "both.jpg"), filepath.Join(from, "only here.jpg"), filepath.Join(to, "both.jpg")} {
		os.WriteFile(at, []byte("jpeg"), 0o600)
	}
	if stayed := clearMoved(from, to, []string{"both.jpg", "only here.jpg"}); stayed != 1 {
		t.Errorf("%d stayed", stayed)
	}
	if _, err := os.Stat(filepath.Join(from, "only here.jpg")); err != nil {
		t.Error("the only copy was cleared")
	}
	if _, err := os.Stat(filepath.Join(from, "both.jpg")); err == nil {
		t.Error("a copy that is safely over is cleared")
	}
}

// regression: a folder whose name has an accent lost a letter of every path under it.
func TestRegressionMovingFromAFolderWithAnAccent(t *testing.T) {
	s := testStore(t)
	from := filepath.Join(t.TempDir(), "Médias é", "cache")
	to := filepath.Join(t.TempDir(), "new")
	picture := filepath.Join(from, "images", "a.jpg")
	os.MkdirAll(filepath.Dir(picture), 0o700)
	os.WriteFile(picture, []byte("jpeg"), 0o600)
	s.DB.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('a', 'Primary', 0, ?, 't')`, picture)
	s.RelocateCache(from, to, t.TempDir(), slog.New(slog.NewTextHandler(io.Discard, nil)))
	var path string
	s.DB.QueryRow(`SELECT path FROM image WHERE item_id = 'a'`).Scan(&path)
	if path != filepath.Join(to, "images", "a.jpg") {
		t.Errorf("repointed to %q", path)
	}
}
