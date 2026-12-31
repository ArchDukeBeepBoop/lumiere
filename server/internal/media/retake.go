package media

import (
	"database/sql"
	"errors"
	"os"
	"path/filepath"

	"lumiere-server/internal/safefs"
)

// ErrOutOfReach is a file that cannot be read just now: its drive is not attached, most
// often. It says nothing about the file.
var ErrOutOfReach = errors.New("the file is out of reach")

// extractCover is extractEmbeddedCover, replaceable in tests that have no ffmpeg.
var extractCover = extractEmbeddedCover

// RetakeFrame takes a lost frame again, into the place it had. The same file at the same
// moment is the same picture, so its record stands. ErrNoFrame is a file with none to give.
func RetakeFrame(db *sql.DB, ffmpeg, id, out string) error {
	var path string
	var ticks int64
	if err := db.QueryRow(`SELECT COALESCE(path, ''), COALESCE(runtime_ticks, 0) FROM item WHERE id = ?`, id).Scan(&path, &ticks); err != nil {
		return err
	}
	fingerprint := videoFingerprint(path)
	if ffmpeg == "" || fingerprint == "" {
		return ErrOutOfReach
	}
	var failed error
	return retake(out, func(part string) error {
		failed = extractFrame(ffmpeg, path, float64(ticks)/10_000_000, part)
		return failed
	}, func() bool {
		if videoFingerprint(path) == "" {
			return false // the drive went while it was being read
		}
		noteFailure(db, id, fingerprint, failed)
		return !errors.Is(failed, errTooSlow)
	})
}

// RetakeCover takes an album's cover out of its first track again, into the place it
// had. ErrNoFrame is a track with none.
func RetakeCover(db *sql.DB, ffmpeg, album, out string) error {
	track, err := firstTrack(db, album)
	if err != nil {
		return err
	}
	if ffmpeg == "" || videoFingerprint(track) == "" {
		return ErrOutOfReach
	}
	return retake(out, func(part string) error { return extractCover(ffmpeg, track, part) },
		func() bool { return videoFingerprint(track) != "" })
}

// retake writes beside the place and moves it in, so a frame cut short is never shown.
// sure says whether a failure is the file's own.
func retake(out string, take func(part string) error, sure func() bool) error {
	// First, or a folder that is missing reads as a file with no picture in it.
	if err := os.MkdirAll(filepath.Dir(out), 0o755); err != nil {
		return err
	}
	part := out + ".part.jpg" // ffmpeg goes by the ending
	defer os.Remove(part)
	if err := take(part); err != nil {
		if sure() {
			return ErrNoFrame
		}
		return ErrOutOfReach
	}
	return os.Rename(part, out)
}

func firstTrack(db *sql.DB, album string) (track string, err error) {
	err = db.QueryRow(`SELECT path FROM item WHERE parent_id = ? AND type = 'Audio' AND COALESCE(path, '') <> ''
		ORDER BY parent_index_number, index_number LIMIT 1`, album).Scan(&track)
	if errors.Is(err, sql.ErrNoRows) {
		return "", nil
	}
	return track, err
}

// readable says whether an album can be asked for its cover: its files are there to look
// at, or are known to be gone.
func readable(folder, track string) bool {
	if _, err := os.ReadDir(folder); err == nil || folder == "" || safefs.Gone(folder) {
		return track == "" || videoFingerprint(track) != "" || safefs.Gone(track)
	}
	return false
}
