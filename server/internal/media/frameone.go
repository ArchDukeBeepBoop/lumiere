package media

import (
	"crypto/sha256"
	"database/sql"
	"encoding/hex"
	"errors"
	"path/filepath"
	"time"
)

// extractFrame is ExtractFrame, replaceable in tests that have no ffmpeg.
var extractFrame = ExtractFrame

// ErrNoFrame says a frame could not be taken for an item: it is not a file
// this server can read, or ffmpeg is not installed.
var ErrNoFrame = errors.New("no frame could be taken")

// FrameFor takes a frame from one file and makes it the item's picture, now,
// replacing whatever picture it had, one picked by hand too. The app's "Use Frame
// from File", so it is kept as picked by hand itself.
//
// It used to be cut from the scrubbing previews, which meant decoding the
// whole file first and keeping the result; this is one seek.
func FrameFor(db *sql.DB, ffmpeg, imageDir, id string) error {
	out := filepath.Join(imageDir, "chosen", id+"-primary.jpg")
	if _, err := frameOf(db, ffmpeg, id, out); err != nil {
		return err
	}
	tx, err := db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	// The library keeps a picked picture, and an empty place, from anything written over it.
	for _, q := range []string{
		`DELETE FROM image WHERE item_id = ? AND kind = 'Primary' AND idx = 0`,
		`DELETE FROM item_value WHERE item_id = ? AND kind = 'art:removed' AND value = 'Primary'`,
		`DELETE FROM item_value WHERE item_id = ? AND kind IN ('still:other-episode', 'frame:failed')`,
	} {
		if _, err := tx.Exec(q, id); err != nil {
			return err
		}
	}
	if _, err := tx.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?, 'Primary', 0, ?, ?)`,
		id, out, frameTag(out)); err != nil {
		return err
	}
	return tx.Commit()
}

// FrameIfBare takes a frame for an item that has no picture, unless its picture was taken away
// by hand.
func FrameIfBare(db *sql.DB, ffmpeg, imageDir, id string) error {
	var bare bool
	if err := db.QueryRow(`SELECT NOT EXISTS (SELECT 1 FROM image WHERE item_id = ?1 AND kind = 'Primary')
		AND NOT EXISTS (SELECT 1 FROM item_value WHERE item_id = ?1 AND kind = 'art:removed' AND value = 'Primary')`,
		id).Scan(&bare); err != nil || !bare {
		return err
	}
	out := filepath.Join(imageDir, "frames", id+".jpg")
	fingerprint, err := frameOf(db, ffmpeg, id, out)
	if errors.Is(err, ErrNoFrame) {
		return nil
	}
	if err != nil {
		return err
	}
	return recordFrame(db, id, out, fingerprint)
}

// frameOf takes the frame, and says which version of the file it is of.
func frameOf(db *sql.DB, ffmpeg, id, out string) (string, error) {
	var path string
	var ticks int64
	err := db.QueryRow(`SELECT COALESCE(path, ''), COALESCE(runtime_ticks, 0) FROM item
		WHERE id = ? AND is_folder = 0 AND type IN ('Video', 'Movie', 'Episode')`, id).Scan(&path, &ticks)
	if err != nil && !errors.Is(err, sql.ErrNoRows) {
		return "", err
	}
	fingerprint := videoFingerprint(path)
	if ffmpeg == "" || path == "" || fingerprint == "" {
		return "", ErrNoFrame
	}
	return fingerprint, extractFrame(ffmpeg, path, float64(ticks)/10_000_000, out)
}

// frameTag is new each time, so every client fetches the picture again.
func frameTag(out string) string {
	sum := sha256.Sum256([]byte(out + time.Now().String()))
	return hex.EncodeToString(sum[:8])
}

// recordFrame points an item's Primary picture at a frame just taken.
func recordFrame(db *sql.DB, id, out, fingerprint string) error {
	setFrameValue(db, id, "frame:source", fingerprint)
	setFrameValue(db, id, "frame:failed", "")
	tag := frameTag(out)
	setFrameValue(db, id, "frame:looked", tag)
	if _, err := db.Exec(`
		INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?, 'Primary', 0, ?, ?)
		ON CONFLICT(item_id, kind, idx) DO UPDATE SET path = excluded.path, tag = excluded.tag`,
		id, out, tag); err != nil {
		return err
	}
	db.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = 'still:other-episode'`, id)
	return nil
}
