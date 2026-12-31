package store

import (
	"os"
	"path/filepath"
	"strings"
)

// Whose a picture folder is.
//
// The library names its pictures by full path, so a copy of the library names the
// original's. A server started on a copy must leave them where they are: it may move,
// clear or write in a folder only if that is its own. Each folder says whose it is.

// ownerNote is the file in a picture folder that names its server's data folder.
const ownerNote = ".belongs-to"

// OwnsPictures says whether the server of dataDir may write in, move or clear a picture
// folder. Not known is no.
func OwnsPictures(folder, dataDir string) bool {
	if sameFolder(filepath.Dir(folder), dataDir) {
		return true
	}
	note, err := os.ReadFile(filepath.Join(folder, ownerNote))
	if err == nil {
		owner := strings.TrimSpace(string(note))
		return owner == "" || sameFolder(owner, dataDir) || !libraryIn(owner)
	}
	if !os.IsNotExist(err) {
		return false
	}
	// No note yet: a folder beside a library is that library's.
	return !libraryIn(filepath.Dir(folder))
}

// ClaimPictures notes that a picture folder is the server of dataDir's.
func ClaimPictures(folder, dataDir string) error {
	if err := os.MkdirAll(folder, 0o700); err != nil {
		return err
	}
	return os.WriteFile(filepath.Join(folder, ownerNote), []byte(filepath.Clean(dataDir)+"\n"), 0o600)
}

// libraryIn says whether a folder holds a library, or may: one that cannot be looked
// at, or is on a drive that is not attached, is not known to be without.
func libraryIn(folder string) bool {
	if _, err := os.Stat(filepath.Join(folder, "library.db")); err == nil || !os.IsNotExist(err) {
		return true
	}
	if _, err := os.Stat(folder); err == nil {
		return false
	}
	return strings.HasPrefix(filepath.Clean(folder), "/Volumes/")
}

func sameFolder(a, b string) bool {
	if filepath.Clean(a) == filepath.Clean(b) {
		return true
	}
	x, errX := os.Stat(a)
	y, errY := os.Stat(b)
	return errX == nil && errY == nil && os.SameFile(x, y)
}
