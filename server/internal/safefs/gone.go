package safefs

import (
	"errors"
	"io"
	"os"
	"path/filepath"
	"strings"
	"syscall"
)

// Gone says that a file is not there. A file that could not be looked at, or is on a
// drive that is not attached, is not known to be gone, and the answer is no.
func Gone(path string) bool {
	_, err := os.Lstat(path)
	return os.IsNotExist(err) && Attached(path)
}

// Readable says that a file can be opened and read just now.
func Readable(path string) bool {
	f, err := os.Open(path)
	if err != nil {
		return false
	}
	defer f.Close()
	var first [1]byte
	_, err = f.Read(first[:])
	return err == nil || errors.Is(err, io.EOF)
}

// Attached says whether the drive a path is on is there. A folder left behind in
// /Volumes under a drive's name is not the drive.
func Attached(path string) bool {
	rest, external := strings.CutPrefix(filepath.Clean(path), "/Volumes/")
	if !external {
		return true
	}
	name, _, _ := strings.Cut(rest, "/")
	drive := filepath.Join("/Volumes", name)
	if info, err := os.Lstat(drive); err == nil && info.Mode()&os.ModeSymlink != 0 {
		return true // the Mac's own disk
	}
	var here, above syscall.Stat_t
	if syscall.Stat(drive, &here) != nil || syscall.Stat("/Volumes", &above) != nil {
		return false
	}
	return here.Dev != above.Dev
}
