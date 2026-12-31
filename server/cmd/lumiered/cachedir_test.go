package main

import (
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"testing"
	"time"

	"lumiere-server/internal/config"
	"lumiere-server/internal/store"
)

// regression: a server started on a copy of the library took the original's pictures,
// and one told to use the original's folder would have written in it.
func TestRegressionAServerOnACopyUsesItsOwnPictureFolder(t *testing.T) {
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	dataDir := t.TempDir()
	s, err := store.Open(dataDir)
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	cfg := config.Config{DataDir: dataDir}
	useCacheFolder(s, &cfg, quiet)
	picture := filepath.Join(cfg.CacheDir, "images", "metadata", "a-primary.jpg")
	os.MkdirAll(filepath.Dir(picture), 0o700)
	os.WriteFile(picture, []byte("jpeg"), 0o600)
	s.SetMeta("cache_root", cfg.CacheDir)
	s.DB.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('a', 'Primary', 0, ?, 't')`, picture)

	for _, told := range []string{"", cfg.CacheDir} {
		other := t.TempDir()
		if _, err := s.DB.Exec(`VACUUM INTO ?`, filepath.Join(other, "library.db")); err != nil {
			t.Fatal(err)
		}
		twin, err := store.Open(other)
		if err != nil {
			t.Fatal(err)
		}
		theirs := config.Config{DataDir: other, CacheDir: told}
		useCacheFolder(twin, &theirs, quiet)
		time.Sleep(200 * time.Millisecond) // the move it would make is in the background
		twin.Close()
		if theirs.CacheDir != filepath.Join(other, "cache") {
			t.Errorf("told %q, the copy writes in %s", told, theirs.CacheDir)
		}
		if _, err := os.Stat(picture); err != nil {
			t.Fatal("the original's picture is gone")
		}
	}
}

// regression: with its settings file gone the server took "nothing chosen" for the choice and
// moved every picture off the drive they were kept on.
func TestRegressionThePicturesStayWhenTheChoiceCannotBeRead(t *testing.T) {
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	dataDir, drive := t.TempDir(), filepath.Join(t.TempDir(), "Pictures")
	s, err := store.Open(dataDir)
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	cfg := config.Config{DataDir: dataDir, CacheDir: drive}
	useCacheFolder(s, &cfg, quiet)
	s.SetCacheRoot(drive)
	picture := filepath.Join(drive, "a.jpg")
	os.WriteFile(picture, []byte("jpeg"), 0o600)

	again := config.Config{DataDir: dataDir, CacheUnknown: true}
	useCacheFolder(s, &again, quiet)
	time.Sleep(200 * time.Millisecond)
	if _, err := os.Stat(picture); err != nil || again.CacheDir != drive || s.CacheRoot("") != drive {
		t.Errorf("the pictures are kept in %s now, and the library says %s: %v", again.CacheDir, s.CacheRoot(""), err)
	}
	// Chosen on purpose, they do move.
	home := config.Config{DataDir: dataDir}
	useCacheFolder(s, &home, quiet)
	for range 50 {
		if time.Sleep(20 * time.Millisecond); s.CacheRoot("") != drive {
			break
		}
	}
	if own := filepath.Join(dataDir, "cache"); s.CacheRoot("") != own {
		t.Errorf("still in %s", s.CacheRoot(""))
	}
}
