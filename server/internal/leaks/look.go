package leaks

import (
	"bufio"
	"bytes"
	"errors"
	"io"
	"io/fs"
	"os"
	"path/filepath"
)

// Place is one thing that is looked through: its name on screen, and its files.
type Place struct {
	Name  string
	Files []string // patterns, as filepath.Glob takes them
	// Ours is a log Lumiere writes itself. A name found in one is written over with stars.
	Ours bool
}

// Found is what one place held.
type Found struct {
	Place  string
	Names  int
	Hidden bool // written over
}

const (
	longestLine = 1 << 20
	// largest is the most of a file that is not a log to take in. One beyond it is not read.
	largest = 64 << 20
)

// Look goes through the places. unread is how many files could not be: that is not "nothing found".
func Look(places []Place, f *Finder) (found []Found, unread int) {
	for _, p := range places {
		names := map[*name]bool{}
		hidden := p.Ours
		for _, pattern := range p.Files {
			files, _ := filepath.Glob(pattern)
			for _, path := range files {
				if info, err := os.Lstat(path); err != nil || !info.Mode().IsRegular() {
					continue
				}
				read := readThrough
				if p.Ours {
					read = writeOver
				}
				held, covered, err := read(path, f)
				if err != nil && !errors.Is(err, fs.ErrNotExist) {
					unread++
				}
				hidden = hidden && covered
				for n := range held {
					names[n] = true
				}
			}
		}
		if len(names) > 0 {
			found = append(found, Found{Place: p.Name, Names: len(names), Hidden: hidden})
		}
	}
	return found, unread
}

// readThrough finds the names in a file and leaves it as it is.
func readThrough(path string, f *Finder) (held map[*name]bool, covered bool, err error) {
	file, err := os.Open(path)
	if err != nil {
		return nil, false, err
	}
	defer file.Close()
	raw, err := io.ReadAll(io.LimitReader(file, largest+1))
	if err != nil {
		return nil, false, err
	}
	if len(raw) > largest {
		return nil, false, errors.New("too large to look through")
	}
	held = map[*name]bool{}
	for _, text := range texts(raw) {
		f.each(text, func(n *name, _ span) { held[n] = true })
	}
	return held, len(held) == 0, nil
}

// writeOver finds the names in a log and writes stars over them. Each keeps its length and its
// place, so the log can go on being written meanwhile.
func writeOver(path string, f *Finder) (held map[*name]bool, covered bool, err error) {
	file, err := os.OpenFile(path, os.O_RDWR, 0)
	if errors.Is(err, fs.ErrPermission) {
		return readThrough(path, f)
	}
	if err != nil {
		return nil, false, err
	}
	defer file.Close()

	held, covered = map[*name]bool{}, true
	in := bufio.NewReaderSize(file, longestLine)
	for at := int64(0); ; {
		line, err := in.ReadSlice('\n')
		f.each(line, func(n *name, s span) {
			held[n] = true
			if _, err := file.WriteAt(bytes.Repeat([]byte("*"), s.to-s.from), at+int64(s.from)); err != nil {
				covered = false
			}
		})
		at += int64(len(line))
		if err == io.EOF {
			return held, covered, nil
		}
		if err != nil && !errors.Is(err, bufio.ErrBufferFull) {
			return held, false, err
		}
	}
}
