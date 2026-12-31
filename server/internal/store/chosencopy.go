package store

import (
	"bytes"
	"os"
	"path/filepath"
	"time"

	"lumiere-server/internal/safefs"
)

// chosenKept is how long a copy outlives the last title that wore it: as long as the oldest
// database backup, which may be restored and want it.
const chosenKept = WeeksKept * 7 * 24 * time.Hour

// CopyChosen copies the pictures chosen by hand into dir/chosen. Every other picture can be
// fetched or made again; these may have been somebody's own files.
func (s *Store) CopyChosen(dir string) error {
	root := s.CacheRoot("")
	if root == "" {
		return nil
	}
	from := filepath.Join(root, "images", "chosen")
	worn, err := s.ids(`SELECT path FROM image WHERE path LIKE ? ESCAPE '\'`, likeEscape(from)+"/%")
	if err != nil || len(worn) == 0 {
		return err
	}
	to := filepath.Join(dir, "chosen")
	if err := os.MkdirAll(to, 0o700); err != nil {
		return err
	}
	now := time.Now()
	for _, path := range worn {
		copied := filepath.Join(to, filepath.Base(path))
		body, err := os.ReadFile(path)
		if err == nil {
			if have, _ := os.ReadFile(copied); !bytes.Equal(have, body) {
				if err := safefs.WriteFile(to, copied, body, 0o600); err != nil {
					return err
				}
			}
		}
		// The copy's date is when it was last worn, there or lost.
		os.Chtimes(copied, now, now)
	}
	entries, err := os.ReadDir(to)
	if err != nil {
		return err
	}
	for _, e := range entries {
		if info, err := e.Info(); err == nil && info.Mode().IsRegular() && now.Sub(info.ModTime()) > chosenKept {
			os.Remove(filepath.Join(to, e.Name()))
		}
	}
	return nil
}
