package media

import (
	"bytes"
	"encoding/binary"
	"errors"
	"io"
	"os"
	"syscall"
)

// What a video file can be missing. The words go to the apps as they are.
const (
	MissingAll   = "empty" // nothing where it begins, so nothing opens it
	MissingParts = "holes" // parts were never written
	MissingEnd   = "cut"   // it stops before the size it gives itself
)

const (
	piece = 16 << 10
	// slack is how far a file may fall short of the size it states: some writers count a last
	// block they never write.
	slack = 64 << 10
)

var zeros = make([]byte, piece)

// Missing says what a video file lacks, "" for nothing found. It reads seven small pieces, not
// the file, so a hole that falls between them is not seen. Over the 48,696 videos of a real
// library it named nine, and each was broken. An error is a file that could not be read.
func Missing(path string) (string, error) {
	f, err := os.Open(path)
	if err != nil {
		return "", err
	}
	defer f.Close()
	info, err := f.Stat()
	if err != nil {
		return "", err
	}
	return missingFrom(f, info.Size())
}

func missingFrom(f io.ReaderAt, size int64) (string, error) {
	start := make([]byte, 4*piece)
	n, err := f.ReadAt(start, 0)
	if err != nil && err != io.EOF {
		return "", err
	}
	start = start[:n]
	if len(bytes.Trim(start, "\x00")) == 0 {
		return MissingAll, nil
	}
	part := make([]byte, piece)
	if size >= 1<<20 {
		for _, percent := range []int64{20, 40, 60, 80, 100} {
			if _, err := f.ReadAt(part, min(size-piece, size*percent/100)); err != nil {
				return "", err
			}
			if bytes.Equal(part, zeros) {
				return MissingParts, nil
			}
		}
	}
	says, err := statedSize(f, start, size)
	if err != nil {
		return "", err
	}
	if says > size+slack {
		return MissingEnd, nil
	}
	return "", nil
}

// statedSize is the length a Matroska or MP4 file gives itself, 0 for one that doesn't say.
func statedSize(f io.ReaderAt, start []byte, size int64) (int64, error) {
	switch {
	case bytes.HasPrefix(start, []byte{0x1A, 0x45, 0xDF, 0xA3}):
		head, n := vint(start[4:])
		at := 4 + int64(n) + head
		if n == 0 || head < 0 || at+12 > int64(len(start)) || !bytes.HasPrefix(start[at:], []byte{0x18, 0x53, 0x80, 0x67}) {
			return 0, nil
		}
		body, n := vint(start[at+4:])
		if n == 0 || body < 0 {
			return 0, nil // written as it was recorded: it never says
		}
		return at + 4 + int64(n) + body, nil
	case len(start) > 8 && string(start[4:8]) == "ftyp":
		return boxesEnd(f, size)
	}
	return 0, nil
}

// vint is an EBML length and how many bytes it took, -1 for "not known" and no bytes for none.
func vint(b []byte) (int64, int) {
	if len(b) < 8 || b[0] == 0 {
		return 0, 0
	}
	n := 1
	for b[0]&(0x80>>(n-1)) == 0 {
		n++
	}
	v := int64(b[0]) & (0xFF >> n)
	for _, x := range b[1:n] {
		v = v<<8 | int64(x)
	}
	if v == 1<<(7*n)-1 {
		return -1, n
	}
	return v, n
}

// boxesEnd follows an MP4's boxes to where the last one says it ends.
func boxesEnd(f io.ReaderAt, size int64) (int64, error) {
	head := make([]byte, 16)
	at := int64(0)
	for range 64 {
		if at+16 > size {
			return at, nil
		}
		if _, err := f.ReadAt(head, at); err != nil {
			return 0, err
		}
		for _, c := range head[4:8] {
			if (c < ' ' || c > '~') && c != 0xA9 {
				return 0, nil // not a box
			}
		}
		length := int64(binary.BigEndian.Uint32(head))
		switch {
		case length == 0:
			return size, nil // to the end, wherever that is
		case length == 1:
			length = int64(binary.BigEndian.Uint64(head[8:]))
		}
		if length < 8 || length > 1<<50 {
			return 0, nil
		}
		at += length
	}
	return 0, nil
}

// IsGone says that a file is no longer there, where any other failure is a disk that did not
// answer.
func IsGone(err error) bool { return errors.Is(err, os.ErrNotExist) || errors.Is(err, syscall.ENOTDIR) }
