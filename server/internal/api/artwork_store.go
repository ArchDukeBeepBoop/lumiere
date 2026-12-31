package api

import (
	"lumiere-server/internal/metadata"
	"os"
	"path/filepath"
	"strings"

	"lumiere-server/internal/safefs"
)

// store writes a picture chosen by hand and points the item at it.
func (h ArtworkHandler) store(itemID, kind string, picture metadata.Picture) error {
	dir := filepath.Join(h.ImageDir, "chosen")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	path := filepath.Join(dir, itemID+"-"+strings.ToLower(kind)+picture.Ext)
	var previous string
	h.Store.DB.QueryRow(`SELECT path FROM image WHERE item_id = ? AND kind = ? AND idx = 0`, itemID, kind).Scan(&previous)
	if err := safefs.WriteFile(dir, path, picture.Body, 0o600); err != nil {
		return err
	}
	// Chosen by hand, so no longer removed.
	if _, err := h.Store.DB.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = 'art:removed' AND value = ?`, itemID, kind); err != nil {
		return err
	}
	// A content hash for the tag, so the client's artwork cache — which keys on
	// the tag and never revalidates — shows the new picture immediately rather
	// than the one it already has under the same name.
	if err := h.Store.SetImage(itemID, kind, path, picture.Tag, len(picture.Body)); err != nil {
		return err
	}
	// The picture it replaces is gone at once, not left for the daily sweep:
	// a choice replaces the old one for good.
	if previous != path {
		h.removeUnshown(previous)
	}
	return nil
}
