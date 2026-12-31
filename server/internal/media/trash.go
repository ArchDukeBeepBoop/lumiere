package media

import (
	"errors"
	"fmt"
	"io/fs"
	"os"
	"os/user"
	"path/filepath"
	"strings"
	"time"
)

// Trash moves a file or folder to the Trash, and never unlinks it.
//
// The one place this server touches media on disk, and the Trash is what
// makes that tolerable: a mistake is a drag back out of a folder rather than
// a restore from a backup. macOS keeps a Trash per volume — `.Trashes/<uid>`
// on an external drive, `~/.Trash` on the boot disk — and a move has to stay
// on the volume the file is on or it becomes a copy.
//
// Finder appends a time to a name the Trash already has; so does this, and a number when that
// is taken too. Moving onto a name that is there replaces it for good: three seasons' "01.mkv"
// deleted in one second left two of them (2026-12-27).
func Trash(path string) (string, error) {
	if _, err := os.Lstat(path); err != nil {
		return "", err
	}
	dest, err := TrashDir(path)
	if err != nil {
		return "", err
	}
	name := filepath.Base(path)
	ext := filepath.Ext(name)
	target := filepath.Join(dest, name)
	for n := 1; n < 10_000; n++ {
		taken, err := MoveNew(path, target)
		if err != nil {
			return "", fmt.Errorf("move to trash: %w", err)
		}
		if !taken {
			return target, nil
		}
		stamp := time.Now().Format("15.04.05")
		if n > 1 {
			stamp += fmt.Sprintf(" %d", n)
		}
		target = filepath.Join(dest, strings.TrimSuffix(name, ext)+" "+stamp+ext)
	}
	return "", errors.New("move to trash: no free name there")
}

// PutBack moves a file out of the Trash to where it was, never over something that is there.
func PutBack(from, to string) error {
	if !strings.Contains(from, "/.Trash") {
		return errors.New("not in a Trash")
	}
	taken, err := MoveNew(from, to)
	if taken {
		return errors.New("something else is there now")
	}
	return err
}

// moveIfFree is MoveNew where the disk cannot do it in one step.
func moveIfFree(from, to string) (taken bool, err error) {
	if _, err := os.Lstat(to); err == nil {
		return true, nil
	} else if !errors.Is(err, fs.ErrNotExist) {
		return false, err
	}
	return false, os.Rename(from, to)
}

// TrashDir is the Trash of the disk a file is on. A variable so a test has its own.
var TrashDir = trashDir

func trashDir(path string) (string, error) {
	u, err := user.Current()
	if err != nil {
		return "", err
	}
	if strings.HasPrefix(path, "/Volumes/") {
		parts := strings.SplitN(strings.TrimPrefix(path, "/Volumes/"), "/", 2)
		if len(parts) == 2 {
			dir := filepath.Join("/Volumes", parts[0], ".Trashes", u.Uid)
			if err := os.MkdirAll(dir, 0o700); err == nil {
				return dir, nil
			}
			// A volume that will not take a Trash folder — a network share,
			// typically — is one where a "delete" cannot be undone. Refuse
			// rather than fall through to a real unlink.
			return "", errors.New("this volume has no Trash; the file was not touched")
		}
	}
	dir := filepath.Join(u.HomeDir, ".Trash")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", err
	}
	return dir, nil
}
