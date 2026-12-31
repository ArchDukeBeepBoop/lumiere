package scanner

import (
	"io/fs"
	"path/filepath"
	"slices"

	"lumiere-server/internal/safefs"
)

// unread is the libraries that are not among the ones read.
func unread(all, read []Root) []Root {
	var left []Root
	for _, root := range all {
		if !slices.Contains(read, root) {
			left = append(left, root)
		}
	}
	return left
}

// whereTheyWent is which of these libraries hold a file of the same name and
// size as one that has gone missing. They are read as well before it is removed,
// so that a file moved there keeps its picture and what was watched. A library
// that cannot be looked through is read too: not known is not "not there".
func (s *Scanner) whereTheyWent(others []Root) []Root {
	gone := map[string][]int64{}
	for _, library := range s.pass.deferred {
		for _, m := range library.gone {
			if safefs.Gone(m.path) {
				gone[m.key.base] = append(gone[m.key.base], m.key.size)
			}
		}
	}
	if len(gone) == 0 {
		return nil
	}
	var holding []Root
	for _, root := range others {
		holds := false
		err := filepath.WalkDir(root.Path, func(path string, d fs.DirEntry, err error) error {
			if err != nil {
				if path == root.Path {
					return err
				}
				return fs.SkipDir
			}
			if d.IsDir() || len(gone[d.Name()]) == 0 {
				return nil
			}
			if info, err := d.Info(); err != nil || slices.Contains(gone[d.Name()], info.Size()) {
				holds = true
				return fs.SkipAll
			}
			return nil
		})
		if holds || err != nil {
			holding = append(holding, root)
		}
	}
	return holding
}

// filesIn is how many files these libraries hold, as last read.
func (s *Scanner) filesIn(roots []Root) int {
	files := 0
	for _, root := range roots {
		if known, err := s.knownPaths(root.LibraryID); err == nil {
			files += len(known)
		}
	}
	return files
}
