package media

import (
	"io"
	"os"
)

// Hollow says that a file has nothing where it should begin: its size was set aside for a
// download that never came. No player opens one, and no repair can bring back what was never
// written. A disc image starts with 32 KB of zeros, so twice that is looked at.
func Hollow(f io.ReaderAt) bool {
	start := make([]byte, 64<<10)
	n, err := f.ReadAt(start, 0)
	if err != nil && err != io.EOF {
		return false
	}
	for _, b := range start[:n] {
		if b != 0 {
			return false
		}
	}
	return true
}

// HollowFile is Hollow for a path. A file that cannot be read is not known to be.
func HollowFile(path string) bool {
	f, err := os.Open(path)
	if err != nil {
		return false
	}
	defer f.Close()
	return Hollow(f)
}
