package store

import (
	"io"
	"io/fs"
	"log/slog"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"unicode/utf8"
)

// Moving the pictures to the folder chosen for them.
//
// Copied first, while the server keeps serving from where they are; then the
// database's paths are repointed in one transaction; only then is the old
// folder cleared, one file at a time, and only of what is in the new one. A
// move cut short — the drive pulled half-way — leaves everything where it was,
// and the next start carries on from what was already copied.

const metaCacheRoot = "cache_root"

var relocating sync.Mutex

// CacheRoot is the folder the database's pictures were last moved to, or
// fallback when they never have been.
func (s *Store) CacheRoot(fallback string) string {
	if v, _ := s.Meta(metaCacheRoot); v != "" {
		return v
	}
	return fallback
}

// SetCacheRoot records the folder the library's pictures are in, for the passes that
// must tell a picture kept here from one kept elsewhere.
func (s *Store) SetCacheRoot(folder string) error { return s.SetMeta(metaCacheRoot, folder) }

// RelocateCache moves everything kept under from to to, for the server of dataDir. A
// folder that is another server's stays as it is: see OwnsPictures.
func (s *Store) RelocateCache(from, to, dataDir string, log *slog.Logger) {
	if !relocating.TryLock() {
		return
	}
	defer relocating.Unlock()
	from, to = filepath.Clean(from), filepath.Clean(to)
	if from == to || strings.HasPrefix(to, from+string(filepath.Separator)) {
		return
	}
	if !OwnsPictures(from, dataDir) {
		log.Warn("these pictures belong to another server; they are shown from where they are, and stay there", "folder", from)
		return
	}
	if _, err := os.Stat(from); err != nil {
		// Nothing there to bring — or its drive is not attached, in which
		// case the move waits for the next start with it plugged in.
		if os.IsNotExist(err) && !strings.HasPrefix(from, "/Volumes/") {
			s.SetMeta(metaCacheRoot, to)
		}
		return
	}
	log.Info("moving pictures to the chosen folder", "from", from, "to", to)
	files, copied, err := copyTree(from, to)
	if err != nil {
		log.Warn("moving pictures stopped; nothing changed, it carries on at the next start", "error", err)
		return
	}
	tx, err := s.DB.Begin()
	if err != nil {
		return
	}
	defer tx.Rollback()
	// Characters, not bytes: SQLite's substr counts "é" as one.
	res, err := tx.Exec(`UPDATE image SET path = ? || substr(path, ?) WHERE path LIKE ? ESCAPE '\'`,
		to, utf8.RuneCountInString(from)+1, likeEscape(from)+"/%")
	if err != nil {
		log.Warn("repointing pictures failed; nothing changed", "error", err)
		return
	}
	if _, err := tx.Exec(`INSERT INTO meta (key, value) VALUES (?, ?)
		ON CONFLICT(key) DO UPDATE SET value = excluded.value`, metaCacheRoot, to); err != nil {
		return
	}
	if tx.Commit() != nil {
		return
	}
	rows, _ := res.RowsAffected()
	named := -1 // not read is not none: the old folder then stays
	s.DB.QueryRow(`SELECT count(*) FROM image WHERE path LIKE ? ESCAPE '\'`, likeEscape(from)+"/%").Scan(&named)
	stayed := len(files)
	if named == 0 {
		stayed = clearMoved(from, to, files)
	}
	log.Info("pictures moved", "files", copied, "pictures", rows, "to", to, "left in the old folder", stayed)
}

// clearMoved removes from the old folder each file that is in the new one, then the
// folders that leaves empty; returns how many files it had to leave.
func clearMoved(from, to string, files []string) int {
	stayed := 0
	for _, rel := range files {
		if info, err := os.Stat(filepath.Join(to, rel)); err != nil || !info.Mode().IsRegular() ||
			os.Remove(filepath.Join(from, rel)) != nil {
			stayed++
		}
	}
	os.Remove(filepath.Join(from, ownerNote))
	var folders []string
	filepath.WalkDir(from, func(path string, d fs.DirEntry, err error) error {
		if err == nil && d.IsDir() {
			folders = append(folders, path)
		}
		return nil
	})
	for i := len(folders) - 1; i >= 0; i-- {
		os.Remove(folders[i]) // only if it is empty
	}
	return stayed
}

// copyTree copies every file under from into to, leaving one that is there already
// and no older; returns every file that is now in both, and how many it copied.
func copyTree(from, to string) (files []string, copied int, err error) {
	err = filepath.WalkDir(from, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		rel, _ := filepath.Rel(from, path)
		dest := filepath.Join(to, rel)
		if d.IsDir() {
			return os.MkdirAll(dest, 0o755)
		}
		if !d.Type().IsRegular() || rel == ownerNote {
			return nil
		}
		info, err := d.Info()
		if err != nil {
			return err
		}
		// Whole, since it was renamed into place. Newer than the old one when a
		// picture was replaced while the rest were being copied.
		have, err := os.Stat(dest)
		if err != nil || have.ModTime().Before(info.ModTime()) {
			if err := copyCacheFile(path, dest); err != nil {
				return err
			}
			copied++
		}
		files = append(files, rel)
		return nil
	})
	return files, copied, err
}

func copyCacheFile(from, to string) error {
	in, err := os.Open(from)
	if err != nil {
		return err
	}
	defer in.Close()
	tmp := to + ".part"
	out, err := os.Create(tmp)
	if err != nil {
		return err
	}
	if _, err := io.Copy(out, in); err != nil {
		out.Close()
		os.Remove(tmp)
		return err
	}
	if err := out.Close(); err != nil {
		os.Remove(tmp)
		return err
	}
	return os.Rename(tmp, to)
}
