package scanner

import (
	"database/sql"
	"log/slog"
	"path/filepath"
	"strings"
)

// A show made out of a plain folder.
//
// In a library of folders, one file named "Episode 1" or "S01E02" among loose
// videos made a show with the folder's name, and the folder was listed twice.
// A numbered file is an episode there only when the folder it sits in is not
// mostly loose videos. A real show kept in such a library stays one.

type rowQuerier interface {
	QueryRow(query string, args ...any) *sql.Row
}

const plainLibrary = `EXISTS (
	SELECT 1 FROM library_folder lf JOIN item v ON v.id = lf.view_id
	WHERE lf.folder_id = ? AND COALESCE(v.collection_type, '') IN ('', 'homevideos', 'folders', 'mixed'))`

// amongLooseVideos says a file in a plain folder library has more loose videos
// beside it than episodes, itself not counted.
func amongLooseVideos(q rowQuerier, libraryID, path string) (bool, error) {
	dir := filepath.Dir(path)
	var among bool
	// The range is everything under dir; '0' is the character after '/'.
	err := q.QueryRow(`SELECT `+plainLibrary+` AND (
		SELECT COALESCE(SUM(CASE type WHEN 'Video' THEN 1 ELSE -1 END), 0) FROM item
		WHERE path > ? AND path < ? AND path <> ?
		  AND type IN ('Video', 'Episode') AND extra_type IS NULL
		  AND instr(substr(path, ?), '/') = 0) > 0`,
		libraryID, dir+"/", dir+"0", path, len([]rune(dir))+2).Scan(&among)
	return among, err
}

// looseTitle is what a loose video is called: its file's name, cleaned.
func looseTitle(path string) (string, int) {
	return CleanTitle(strings.TrimSuffix(filepath.Base(path), filepath.Ext(path)))
}

type folderClip struct{ id, path, library, root string }

func folderShowClips(db *sql.DB) ([]folderClip, error) {
	rows, err := db.Query(`
		SELECT e.id, e.path, e.library_id, COALESCE(l.path, '') FROM item e
		JOIN item l ON l.id = e.library_id
		WHERE e.type = 'Episode' AND e.is_folder = 0 AND e.extra_type IS NULL
		  AND COALESCE(e.path, '') <> ''
		  AND ` + strings.Replace(plainLibrary, "?", "e.library_id", 1))
	if err != nil {
		return nil, err
	}
	var all []folderClip
	for rows.Next() {
		var c folderClip
		if err := rows.Scan(&c.id, &c.path, &c.library, &c.root); err != nil {
			rows.Close()
			return nil, err
		}
		all = append(all, c)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}
	var clips []folderClip
	for _, c := range all {
		among, err := amongLooseVideos(db, c.library, c.path)
		if err != nil {
			return nil, err
		}
		if among && c.root != "" {
			clips = append(clips, c)
		}
	}
	return clips, nil
}

// unfoldFolderShows puts those files back in their folders as videos. Each
// keeps its id, so its watch state, picture and collections stay with it. The
// emptied show goes with store.DropEmptySeries, later in Repair.
func unfoldFolderShows(db *sql.DB, log *slog.Logger) (int, error) {
	clips, err := folderShowClips(db)
	if err != nil || len(clips) == 0 {
		return 0, err
	}
	tx, err := db.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for _, c := range clips {
		parent, err := ensureFolders(tx, c.library, c.root, c.path, 0)
		if err != nil {
			return 0, err
		}
		title, _ := looseTitle(c.path)
		if _, err := tx.Exec(`
			UPDATE item SET type = 'Video', parent_id = ?,
			    series_id = NULL, series_name = NULL, season_id = NULL, season_name = NULL,
			    index_number = NULL, parent_index_number = NULL
			WHERE id = ?`, parent, c.id); err != nil {
			return 0, err
		}
		if err := rename(tx, c.id, title); err != nil {
			return 0, err
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	log.Info("repair: videos taken out of shows made from their folder", "videos", len(clips))
	return len(clips), nil
}

// CountFolderShowClips is how many are left. The trial guards it at zero.
func CountFolderShowClips(db *sql.DB) (int, error) {
	clips, err := folderShowClips(db)
	return len(clips), err
}
