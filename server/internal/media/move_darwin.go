package media

import (
	"errors"

	"golang.org/x/sys/unix"
)

// MoveNew renames, and says so instead when the new name is taken. The system does both in
// one step; a plain rename replaces what is there.
func MoveNew(from, to string) (taken bool, err error) {
	err = unix.RenamexNp(from, to, unix.RENAME_EXCL)
	switch {
	case errors.Is(err, unix.EEXIST):
		return true, nil
	case errors.Is(err, unix.ENOTSUP), errors.Is(err, unix.EINVAL):
		return moveIfFree(from, to)
	}
	return false, err
}
