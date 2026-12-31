package metadata

import (
	"context"
	"os"
	"path/filepath"
	"slices"
	"strings"

	"lumiere-server/internal/safefs"
)

// FetchImage stores a TMDB picture (size and path, "w780/abc.jpg") as an
// item's picture of that kind. For collections; see the api package.
func (e *Enricher) FetchImage(itemID, kind, path string) error {
	return e.fetchImage(itemID, kind, path)
}

func (e *Enricher) fetchImage(itemID, kind, path string) error {
	return e.putImage(itemID, kind, path, false)
}

// ReplaceImage is FetchImage over a picture chosen by hand too, or removed: asked for by name.
func (e *Enricher) ReplaceImage(itemID, kind, path string) error {
	return e.putImage(itemID, kind, path, true)
}

func (e *Enricher) putImage(itemID, kind, path string, replace bool) error {
	if replace && e.Store.IsLocked(itemID, "Images") {
		return nil
	}
	if !replace {
		// Taken off by hand, and to stay off.
		if removed, err := e.Store.ItemValues(itemID, "art:removed"); err != nil || slices.Contains(removed, kind) {
			return err
		}
	}
	picture, err := e.TMDB.Picture(context.Background(), path)
	if err != nil {
		return err
	}
	dir := filepath.Join(e.ImageDir, "metadata")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	file := filepath.Join(dir, itemID+"-"+strings.ToLower(kind)+picture.Ext)
	if err := safefs.WriteFile(dir, file, picture.Body, 0o600); err != nil {
		return err
	}
	tx, err := e.Store.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	if replace {
		// The old one goes in the same step, now that there is one to put in its place.
		for _, q := range []string{
			`DELETE FROM image WHERE item_id = ? AND kind = ? AND idx = 0`,
			`DELETE FROM item_value WHERE item_id = ? AND kind = 'art:removed' AND value = ?`,
		} {
			if _, err := tx.Exec(q, itemID, kind); err != nil {
				return err
			}
		}
	}
	if _, err := tx.Exec(`
		INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?,?,?,?,?)
		ON CONFLICT(item_id, kind, idx) DO UPDATE SET path = excluded.path, tag = excluded.tag`,
		itemID, kind, 0, file, picture.Tag); err != nil {
		return err
	}
	return tx.Commit()
}
