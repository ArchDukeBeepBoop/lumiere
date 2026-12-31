package store

import (
	"encoding/json"
	"os"
	"path/filepath"
	"strings"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/safefs"
)

// LostPicture is a picture on record whose file is gone. The record is worth keeping:
// the folder says where the picture came from, and the tag what it was.
type LostPicture struct {
	Item, Kind string
	Idx        int
	Path, Tag  string
	// Borrowers are the folders and seasons that show it as their own. See containerart.go.
	Borrowers []string
}

// Folder is the folder it was kept in, which each source has its own of: "metadata",
// "frames" and so on. A collection's mosaic is kept in none.
func (l LostPicture) Folder() string {
	if strings.HasSuffix(l.Path, "-mosaic.jpg") {
		return "mosaic"
	}
	return filepath.Base(filepath.Dir(l.Path))
}

// LostPictures lists the pictures on record under root whose files are gone. Left out are
// those of things no longer in the library. Under a drive that is not attached nothing is
// lost.
func (s *Store) LostPictures(root string) ([]LostPicture, error) {
	if !safefs.Attached(root) {
		return nil, nil
	}
	rows, err := s.DB.Query(`
		SELECT g.item_id, g.kind, g.idx, g.path, g.tag FROM image g
		WHERE g.path LIKE ? ESCAPE '\'
		  AND (EXISTS (SELECT 1 FROM item i WHERE i.id = g.item_id)
		       OR EXISTS (SELECT 1 FROM person p WHERE p.person_id = g.item_id))`,
		likeEscape(filepath.Clean(root))+"/%")
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	files := folderListings{}
	borrowers := map[string][]string{} // by path
	var lost []LostPicture
	for rows.Next() {
		var l LostPicture
		if err := rows.Scan(&l.Item, &l.Kind, &l.Idx, &l.Path, &l.Tag); err != nil {
			return nil, err
		}
		there, err := files.has(l.Path)
		if err != nil {
			return nil, err
		}
		switch {
		case there:
		case strings.HasPrefix(l.Tag, inheritedTag):
			borrowers[l.Path] = append(borrowers[l.Path], l.Item)
		default:
			lost = append(lost, l)
		}
	}
	for i := range lost {
		lost[i].Borrowers = borrowers[lost[i].Path]
	}
	return lost, rows.Err()
}

// folderListings answers whether files are there with one reading of each folder, rather
// than a question to the disk for each of 80,000 files.
type folderListings map[string]map[string]bool

func (f folderListings) has(path string) (bool, error) {
	folder := filepath.Dir(path)
	names, read := f[folder]
	if !read {
		entries, err := os.ReadDir(folder)
		if err != nil && !os.IsNotExist(err) {
			return false, err // not read is not empty
		}
		names = make(map[string]bool, len(entries))
		for _, e := range entries {
			names[e.Name()] = true
		}
		f[folder] = names
	}
	return names[filepath.Base(path)], nil
}

// StillLost says whether the record is as it was when the picture was found missing: no
// other picture was chosen for it, or found, in the meantime.
func (s *Store) StillLost(l LostPicture) (bool, error) {
	var n int
	err := s.DB.QueryRow(`SELECT count(*) FROM image WHERE item_id = ? AND kind = ? AND idx = ? AND path = ? AND tag = ?`,
		l.Item, l.Kind, l.Idx, l.Path, l.Tag).Scan(&n)
	return n > 0, err
}

// ReplaceLost records the picture that came in place of a lost one, for whatever borrows
// it as well.
func (s *Store) ReplaceLost(l LostPicture, path, tag string) error {
	return s.settleLost(l, `UPDATE image SET path = ?5, tag = ?6 || ?7 `, path, tag)
}

// DropLost forgets a picture its source no longer has, for whatever borrows it as well, so
// that another can be found.
func (s *Store) DropLost(l LostPicture) error { return s.settleLost(l, `DELETE FROM image `, "", "") }

func (s *Store) settleLost(l LostPicture, change, path, tag string) error {
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	settle := func(item, kind string, idx int, prefix string) error {
		_, err := tx.Exec(change+`WHERE item_id = ?1 AND kind = ?2 AND idx = ?3 AND path = ?4 AND tag = ?6 || ?8`,
			item, kind, idx, l.Path, path, prefix, tag, l.Tag)
		return err
	}
	if err := settle(l.Item, l.Kind, l.Idx, ""); err != nil {
		return err
	}
	for _, borrower := range l.Borrowers {
		if err := settle(borrower, "Primary", 0, inheritedTag); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// AniListPictures is every cover and banner of the entries on file.
func (s *Store) AniListPictures() ([]string, error) {
	rows, err := s.DB.Query(`SELECT value FROM meta WHERE key LIKE 'anilist:%'`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var urls []string
	for rows.Next() {
		var raw string
		if err := rows.Scan(&raw); err != nil {
			return nil, err
		}
		var n anilist.Node
		if json.Unmarshal([]byte(raw), &n) != nil {
			continue // not an entry
		}
		for _, url := range []string{n.Cover, n.Banner} {
			if url != "" && url != anilist.NoBanner {
				urls = append(urls, url)
			}
		}
	}
	return urls, rows.Err()
}
