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
// replacing whatever picture it had. The app's "Use Frame from File".
//
// It used to be cut from the scrubbing previews, which meant decoding the
// whole file first and keeping the result; this is one seek.
func FrameFor(db *sql.DB, ffmpeg, imageDir, id string) error {
	var path string
	var ticks int64
	db.QueryRow(`SELECT COALESCE(path, ''), COALESCE(runtime_ticks, 0) FROM item
		WHERE id = ? AND is_folder = 0 AND type IN ('Video', 'Movie', 'Episode')`, id).Scan(&path, &ticks)
	fingerprint := videoFingerprint(path)
	if ffmpeg == "" || path == "" || fingerprint == "" {
		return ErrNoFrame
	}
	out := filepath.Join(imageDir, "frames", id+".jpg")
	if err := extractFrame(ffmpeg, path, float64(ticks)/10_000_000, out); err != nil {
		return err
	}
	return recordFrame(db, id, out, fingerprint)
}

// recordFrame points an item's Primary picture at a frame just taken, with a
// new tag so every client fetches it again.
func recordFrame(db *sql.DB, id, out, fingerprint string) error {
	setFrameValue(db, id, "frame:source", fingerprint)
	setFrameValue(db, id, "frame:failed", "")
	sum := sha256.Sum256([]byte(out + time.Now().String()))
	tag := hex.EncodeToString(sum[:8])
	if _, err := db.Exec(`
		INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?, 'Primary', 0, ?, ?)
		ON CONFLICT(item_id, kind, idx) DO UPDATE SET path = excluded.path, tag = excluded.tag`,
		id, out, tag); err != nil {
		return err
	}
	db.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = 'still:other-episode'`, id)
	return nil
}
