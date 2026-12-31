package media

import (
	"database/sql"
	"log/slog"
	"path/filepath"

	"lumiere-server/internal/tools"
)

// FindFFmpeg returns the encoder's path, or empty where there is none.
func FindFFmpeg() string { return tools.Find("ffmpeg") }

// Frames gives a picture to every file that has none.
//
// The last resort after the naming pass, which is why it runs after it rather
// than beside it: a scraped poster is better than a frame, and this only
// touches what the scrapers left bare. That is every file in a folder library
// — 3D and My Videos have no provider behind them by design — and every
// episode in a library the providers do not cover, such as home
// videos. Those tiles were grey, and had been grey since the server stopped
// mirroring Jellyfin, which used to grab these frames itself.
//
// Bare means no Primary picture, not no picture at all. A tile draws the
// Primary and nothing else, so a clip carrying only a backdrop is a blank
// tile with a row in the database saying otherwise — one of these was the
// last blank left in My Videos after every missing file had been replaced.
//
// Idempotent: a file with a Primary that is actually on disk is skipped, so
// a poster fetched later is never overwritten and a re-run does nothing. A
// row pointing at a picture that is *not* there is treated as bare too — a
// file moved between folders outlives the frame taken of it at the old path.
func Frames(db *sql.DB, ffmpeg, imageDir string, limit int, log *slog.Logger) (int, error) {
	if ffmpeg == "" {
		return 0, nil
	}
	rows, err := db.Query(`
		SELECT id, path, COALESCE(runtime_ticks, 0) FROM item
		WHERE is_folder = 0 AND path IS NOT NULL AND path <> ''
		  AND type IN ('Video', 'Movie', 'Episode')
		  AND (NOT EXISTS (
			SELECT 1 FROM image g WHERE g.item_id = item.id AND g.kind = 'Primary'
		  ) OR EXISTS (
			-- Another episode's still, from a provider that numbers the show
			-- differently. See store.CorrectProviderTitles.
			SELECT 1 FROM item_value v WHERE v.item_id = item.id AND v.kind = 'still:other-episode'
		  ))
		ORDER BY date_created DESC
		LIMIT ?`, limit)

	if err != nil {
		return 0, err
	}

	var files []bare
	for rows.Next() {
		var f bare
		if err := rows.Scan(&f.id, &f.path, &f.ticks); err != nil {
			rows.Close()
			return 0, err
		}
		files = append(files, f)
	}
	if err := rows.Err(); err != nil {
		return 0, err
	}
	rows.Close()

	// And the ones whose picture is a path that no longer resolves.
	stale, err := staleArtwork(db, imageDir, limit)
	if err != nil {
		return 0, err
	}
	files = append(files, stale...)

	// And the ones whose video changed since their frame was taken. See
	// framecheck.go.
	changed, err := changedFrames(db, limit)
	if err != nil {
		return 0, err
	}
	files = append(files, changed...)

	blank, err := blankFrames(db, limit)
	if err != nil {
		return 0, err
	}
	files = append(files, blank...)

	made := 0
	for _, f := range files {
		fingerprint := videoFingerprint(f.path)
		if fingerprint == "" || failedBefore(db, f.id, fingerprint) {
			continue
		}
		out := filepath.Join(imageDir, "frames", f.id+".jpg")
		if err := extractFrame(ffmpeg, f.path, float64(f.ticks)/10_000_000, out); err != nil {
			// Said once per version of the file, then left alone until it
			// changes: the same broken download logged thirty-five times.
			log.Info("frames: could not extract", "path", f.path, "error", err)
			noteFailure(db, f.id, fingerprint, err)
			continue
		}
		if err := recordFrame(db, f.id, out, fingerprint); err != nil {
			log.Info("frames: could not record", "id", f.id, "error", err)
			continue
		}
		made++
	}
	if made > 0 {
		log.Info("frames: pictures made for bare files", "count", made)
	}
	return made, nil
}
