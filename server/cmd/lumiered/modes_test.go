package main

import (
	"os"
	"path/filepath"
	"testing"

	"lumiere-server/internal/config"
	"lumiere-server/internal/store"
)

// What scan.sh reads: 0 is none, 1 is some, 3 is not known. It looks and changes nothing, since
// it runs beside the real server.
func TestTheLookForPrivateNamesOnlyLooks(t *testing.T) {
	cfg := config.Config{DataDir: t.TempDir()}
	if got := findPrivateNames(cfg); got != 3 {
		t.Errorf("no library answers %d, want 3", got)
	}
	if left, _ := os.ReadDir(cfg.DataDir); len(left) != 0 {
		t.Errorf("it made %v", left)
	}
	s, err := store.Open(cfg.DataDir)
	if err != nil {
		t.Fatal(err)
	}
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('vRoom', 'fRoom')`,
		`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('room', 'Movie', 'The Quiet Orchard', 0, 'fRoom')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	s.SetMeta(store.MetaPrivateLibraries, "vRoom")
	s.Close()
	log := filepath.Join(cfg.DataDir, "logs", "lumiered.log")
	os.MkdirAll(filepath.Dir(log), 0o700)
	for text, want := range map[string]int{"nothing here\n": 0, "opened The.Quiet.Orchard.mkv\n": 1} {
		os.WriteFile(log, []byte(text), 0o600)
		if got := findPrivateNames(cfg); got != want {
			t.Errorf("%q answers %d, want %d", text, got, want)
		}
		if after, _ := os.ReadFile(log); string(after) != text {
			t.Errorf("the log was changed to %q", after)
		}
	}
}
