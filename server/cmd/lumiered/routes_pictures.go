package main

import (
	"log/slog"
	"path/filepath"

	"lumiere-server/internal/api"
	"lumiere-server/internal/config"
	"lumiere-server/internal/store"
)

// keepPictures starts bringing back what is gone from the picture folder. See
// api.PictureKeeper.
func keepPictures(k *api.PictureKeeper, db *store.Store, cfg config.Config, items api.ItemsHandler,
	meta *api.MetadataHandler, log *slog.Logger) {
	images := func() string { return filepath.Join(api.CacheRoot, "images") }
	k.Meta = meta
	k.Containers = api.ContainerHandler{Store: db, Items: items, Log: log, ImageDir: images()}
	k.Suggest = api.CollectionSuggestHandler{Store: db, DataDir: cfg.DataDir, Log: log}
	k.Artists = api.NewArtistPhotos(db, images, log)
	k.Copies = []string{cfg.BackupDir, cfg.BackupMirror}
	meta.Pictures = k.Left
	k.Start()
}
