package scanner

import (
	"database/sql"
	"errors"
	"os"
	"path/filepath"
	"strings"

	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
)

// errForTheScan is a move this cannot settle: the rows stay as they are until a scan reads the disk.
var errForTheScan = errors.New("left for the scan")

// FollowMoves writes what was moved into the rows at once. A scan waits while anything plays, and
// until it ran every client was still told the old place. Only what stays in its library and is the
// same kind of thing where it is now; the rest is a scan's to decide, and is not in the answer.
//
// It believes the disk, not the caller: the old place must be empty and the new one hold the file.
func (s *Scanner) FollowMoves(moves []store.Move) (followed []store.Move, left int, err error) {
	roots, err := RootsFrom(s.Store)
	if err != nil {
		return nil, 0, err
	}
	for _, move := range moves {
		rows := 0
		err := withTx(s.Store.DB, func(tx *sql.Tx) (err error) {
			rows, err = s.follow(tx, roots, move)
			return err
		})
		switch {
		case errors.Is(err, errForTheScan):
			left++
		case err != nil:
			return followed, left, err
		case rows > 0:
			followed = append(followed, move)
		}
	}
	return followed, left, nil
}

// follow moves the rows at and below one path. None is no fault: a subtitle has no row of its own.
func (s *Scanner) follow(tx *sql.Tx, roots []Root, move store.Move) (int, error) {
	from, to := filepath.Clean(move.From), filepath.Clean(move.To)
	// Writes nothing, and holds the library for writing before it is read: a scan may be under way.
	if _, err := tx.Exec(`UPDATE item SET path = path WHERE 0`); err != nil {
		return 0, err
	}
	rows, err := tx.Query(`
		SELECT id, type, path, COALESCE(library_id, ''), is_folder, COALESCE(size, 0) FROM item
		WHERE path = ? OR (path >= ? AND path < ?) ORDER BY path`, from, from+"/", from+"0")
	if err != nil {
		return 0, err
	}
	defer rows.Close()
	type row struct {
		id, kind, path, library string
		folder                  bool
		size                    int64
	}
	var found []row
	for rows.Next() {
		var r row
		if err := rows.Scan(&r.id, &r.kind, &r.path, &r.library, &r.folder, &r.size); err != nil {
			return 0, err
		}
		found = append(found, r)
	}
	if err := rows.Err(); err != nil || len(found) == 0 {
		return 0, err
	}
	rows.Close()

	var root Root
	for _, r := range roots {
		if strings.HasPrefix(to, r.Path+"/") && len(r.Path) > len(root.Path) {
			root = r
		}
	}
	info, err := os.Lstat(to)
	if root.Path == "" || err != nil || !safefs.Gone(from) {
		return 0, errForTheScan
	}
	kind, declared := s.libraryKind(root.LibraryID)
	for _, r := range found {
		path := to + strings.TrimPrefix(r.path, from)
		if r.library != root.LibraryID || r.id == root.LibraryID {
			return 0, errForTheScan
		}
		if r.path == from && (info.IsDir() != r.folder || !r.folder && info.Size() != r.size) {
			return 0, errForTheScan
		}
		var taken bool
		if err := tx.QueryRow(`SELECT EXISTS (SELECT 1 FROM item WHERE path = ?)`, path).Scan(&taken); err != nil {
			return 0, err
		}
		if taken {
			return 0, errForTheScan
		}
		above := 0
		switch {
		case r.kind == "Folder" && r.folder:
		case r.kind == "Video" || r.kind == "Movie":
			layout := s.layoutIn(root.LibraryID, root.Path, kind, declared, path, Describe(root.Path, path))
			if layout.Kind == KindMovie != (r.kind == "Movie") || layout.Kind == KindEpisode {
				return 0, errForTheScan
			}
			if r.kind == "Movie" && mediaSiblings(path) == 1 {
				above = 1 // a film's own folder is the film; see ensureFolders
			}
		default:
			return 0, errForTheScan
		}
		parent, err := ensureFolders(tx, root.LibraryID, root.Path, path, above)
		if err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET path = ?, parent_id = ? WHERE id = ?`, path, parent, r.id); err != nil {
			return 0, err
		}
		if r.folder {
			continue
		}
		was, is := filepath.Dir(r.path)+"/", filepath.Dir(path)+"/"
		if _, err := tx.Exec(`UPDATE stream SET path = ? || substr(path, length(?) + 1) WHERE item_id = ? AND substr(path, 1, length(?)) = ?`,
			is, was, r.id, was, was); err != nil {
			return 0, err
		}
	}
	return len(found), nil
}
