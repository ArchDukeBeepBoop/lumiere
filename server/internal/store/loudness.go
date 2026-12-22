package store

import (
	"database/sql"
	"errors"
	"fmt"
	"time"
)

// How loud each track is, measured once from the file and kept, so the app can
// play an album from 1977 and one from 2017 at the same level. Keyed by the
// file's size too: a replaced file is measured again.
func ensureLoudness(db *sql.DB) error {
	if _, err := db.Exec(`CREATE TABLE IF NOT EXISTS loudness (
		item_id     TEXT PRIMARY KEY,
		size        INTEGER NOT NULL,
		lufs        REAL NOT NULL,
		measured_at TEXT NOT NULL
	)`); err != nil {
		return fmt.Errorf("loudness: %w", err)
	}
	return nil
}

// Loudness is a track's measured level in LUFS, and whether there is one.
func (s *Store) Loudness(itemID string, size int64) (float64, bool, error) {
	var lufs float64
	err := s.DB.QueryRow(`SELECT lufs FROM loudness WHERE item_id = ? AND size = ?`, itemID, size).Scan(&lufs)
	if errors.Is(err, sql.ErrNoRows) {
		return 0, false, nil
	}
	return lufs, err == nil, err
}

// SaveLoudness keeps a measurement.
func (s *Store) SaveLoudness(itemID string, size int64, lufs float64) error {
	_, err := s.DB.Exec(`INSERT INTO loudness (item_id, size, lufs, measured_at) VALUES (?, ?, ?, ?)
		ON CONFLICT(item_id) DO UPDATE SET size = excluded.size, lufs = excluded.lufs, measured_at = excluded.measured_at`,
		itemID, size, lufs, time.Now().UTC().Format(time.RFC3339))
	return err
}
