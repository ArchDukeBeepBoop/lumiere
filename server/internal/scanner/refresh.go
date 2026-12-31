package scanner

import (
	"database/sql"
	"errors"

	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

// Files replaced in place.
//
// The scanner reads a file once, when it first appears: a known path is
// skipped. So a broken download replaced by a good copy under the same name —
// One Piece 1124, all zeros, swapped for a real file — kept the reading the
// broken one got, and Library Health went on calling it unreadable until a
// full rescan that never came. The size is what gives it away: a file that
// changed size since it was read is re-read, cheaply, in the same walk.

//
// The same goes for a file that could not be read when it appeared, its drive
// asleep or dropped: it was filed without a length and stayed so.

// knownFile is what a row says of its file.
type knownFile struct {
	size   int64
	unread bool   // it has no length
	empty  string // the file's fingerprint when it was read and gave none
}

func (s *Scanner) knownFiles(libraryID string) (map[string]knownFile, error) {
	rows, err := s.Store.DB.Query(`
		SELECT path, COALESCE(size, 0), runtime_ticks IS NULL,
		       CASE WHEN runtime_ticks IS NULL THEN COALESCE((SELECT v.value FROM item_value v
		            WHERE v.item_id = item.id AND v.kind = ?), '') ELSE '' END
		FROM item WHERE library_id = ? AND path IS NOT NULL AND is_folder = 0`, probeEmpty, libraryID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	files := map[string]knownFile{}
	for rows.Next() {
		var path string
		var f knownFile
		if err := rows.Scan(&path, &f.size, &f.unread, &f.empty); err != nil {
			return nil, err
		}
		files[path] = f
	}
	return files, rows.Err()
}

// toReread says whether a known file was replaced in place, or never read.
func (s *Scanner) toReread(have knownFile, file Found) bool {
	if file.Size == 0 {
		return false
	}
	return have.size != file.Size || s.FFprobe != "" && have.unread && have.empty != file.fingerprint()
}

// rereadChanged probes each of these files again and writes what it finds.
// Its watch state, title and artwork are the item's and stay.
func (s *Scanner) rereadChanged(changed []Found) int {
	reread := 0
	for _, file := range changed {
		var probe Probe
		if s.FFprobe != "" {
			var err error
			if probe, err = ProbeFile(s.FFprobe, file.Path); errors.Is(err, media.ErrOutOfReach) {
				continue // as it was, so the next scan asks again
			}
		}
		if err := withTx(s.Store.DB, func(tx *sql.Tx) error { return s.writeReading(tx, file, probe) }); err != nil {
			s.Log.Info("scan: could not re-read a file", "path", file.Path, "error", err)
			continue
		}
		s.Log.Info("scan: re-read a file", "path", file.Path)
		reread++
	}
	return reread
}

// readFromFile is what was read out of the file itself, besides the item's own columns.
var readFromFile = []string{
	`DELETE FROM stream WHERE item_id = ? AND COALESCE(is_external, 0) = 0`,
	`DELETE FROM chapter WHERE item_id = ?`,
	`DELETE FROM mkv_segment WHERE item_id = ?`,
	`DELETE FROM mkv_link WHERE item_id = ?`,
	`DELETE FROM file_check WHERE item_id = ?`,
	`DELETE FROM item_value WHERE item_id = ? AND kind IN ('streams:failed', '` + chaptersRead + `')`,
}

func forgetReading(tx *sql.Tx, id string) error {
	for _, q := range readFromFile {
		if _, err := tx.Exec(q, id); err != nil {
			return err
		}
	}
	return nil
}

func (s *Scanner) writeReading(tx *sql.Tx, file Found, probe Probe) error {
	var id string
	var size int64
	var lasted float64
	if err := tx.QueryRow(`SELECT id, COALESCE(size, 0), COALESCE(runtime_ticks, 0) / 10000000.0 FROM item WHERE path = ? AND is_folder = 0`, file.Path).Scan(&id, &size, &lasted); err != nil {
		return err
	}
	replaced := size != file.Size
	if replaced {
		if err := forgetReading(tx, id); err != nil {
			return err
		}
		if sameLength(lasted, probe.DurationSeconds) {
			if err := store.NoteReplaced(tx, id, size, file.Size); err != nil {
				return err
			}
		}
	}
	empty := ""
	if probe.DurationSeconds <= 0 && s.FFprobe != "" {
		empty = file.fingerprint()
	}
	if err := store.SetValue(tx, id, probeEmpty, empty); err != nil {
		return err
	}
	if !replaced && probe.DurationSeconds <= 0 {
		return nil // nothing learnt, and what the row says of it stands
	}
	var ticks any
	if probe.DurationSeconds > 0 {
		ticks = int64(probe.DurationSeconds * 10_000_000)
		writeChapters(tx, id, probe.Chapters)
	}
	_, err := tx.Exec(`UPDATE item SET size = ?, runtime_ticks = ?, container = ?, total_bitrate = ? WHERE id = ?`,
		file.Size, ticks, nullString(probe.Container), nullInt(probe.Bitrate), id)
	return err
}

func withTx(db *sql.DB, fn func(*sql.Tx) error) error {
	tx, err := db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if err := fn(tx); err != nil {
		return err
	}
	return tx.Commit()
}
