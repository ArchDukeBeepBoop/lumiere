package main

import (
	"log/slog"
	"lumiere-server/internal/background"
	"lumiere-server/internal/media"
	"os"
	"path/filepath"

	"lumiere-server/internal/api"
	"lumiere-server/internal/config"
	"lumiere-server/internal/store"
)

// Where pictures live: the folder chosen in Settings (-cache), else the
// data folder's own. Never one that is another server's.
//
// The chosen folder is usually on the media drive, which is unplugged when
// the person is out. A folder that cannot be reached is never created — under
// /Volumes that would make a fake drive on the Mac's own disk, and the real
// one would mount beside it as "Media 1" — so the server uses its own
// folder for that run, and the pictures on the drive come back with it.
//
// Choosing a different folder moves what is already kept: see
// store.RelocateCache, which copies in the background, then repoints the
// database, then clears the old folder.
func useCacheFolder(db *store.Store, cfg *config.Config, log *slog.Logger) {
	own := filepath.Join(cfg.DataDir, "cache")
	chosen := cfg.CacheDir
	if chosen == "" {
		chosen = own
		if cfg.CacheUnknown {
			chosen = db.CacheRoot(own)
		}
	}
	reachable := chosen == own
	if !reachable {
		if info, err := os.Stat(filepath.Dir(chosen)); err == nil && info.IsDir() {
			reachable = os.MkdirAll(chosen, 0o755) == nil
		}
	}
	if !reachable {
		log.Warn("the chosen picture folder is not there (is its drive unplugged?); using the data folder for now",
			"chosen", chosen)
		cfg.CacheDir, api.CacheRoot = own, own
		return
	}
	if !store.OwnsPictures(chosen, cfg.DataDir) {
		log.Warn("the chosen picture folder belongs to another server; using the data folder", "chosen", chosen)
		chosen = own
	}
	cfg.CacheDir, api.CacheRoot = chosen, chosen
	before := db.CacheRoot(own)
	if err := store.ClaimPictures(chosen, cfg.DataDir); err != nil {
		log.Warn("could not note whose the picture folder is", "error", err)
	}
	if before == chosen {
		db.SetCacheRoot(chosen)
		return
	}
	background.Go("cache folder", func() { db.RelocateCache(before, chosen, cfg.DataDir, log) })
}

// sweptImageCache is the resized-artwork cache, swept to its cap once at
// startup in the background.
func sweptImageCache(cfg config.Config, log *slog.Logger) *media.ImageCache {
	imageCache := &media.ImageCache{
		Dir:      filepath.Join(cfg.CacheDir, "images"),
		MaxBytes: cfg.ImageCacheMax,
	}
	// Sweep once at startup, in the background: the cap may have been lowered
	// since the last run. Never before the port opens — with the cache on the
	// media drive it is 99,000 files, and walking them on a drive still
	// spinning up after login held startup for seven seconds, long enough for
	// Lumiere to call the server dead (2026-11-09).
	background.Go("cache folder", func() {
		if err := imageCache.Prune(); err != nil {
			log.Warn("could not sweep the image cache", "error", err)
		}
	})
	return imageCache
}
