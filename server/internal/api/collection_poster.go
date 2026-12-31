package api

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"log/slog"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/mosaic"
	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
)

// memberPoster makes a collection's poster from the first four of its titles, unless someone
// chose its artwork: one that was picked or imported is never replaced. The tag follows the
// titles, so a client's copy is replaced when they change, and nothing is drawn when they
// have not.
func memberPoster(s *store.Store, dir, id string, log *slog.Logger) {
	if dir == "" {
		return
	}
	ours, posters := s.CollectionPosters(id)
	if !ours || len(posters) == 0 || slices.ContainsFunc(posters, safefs.Gone) {
		return // one of them is on its way back. See PictureKeeper
	}
	sum := sha256.Sum256([]byte(strings.Join(posters, "\n")))
	tag, out := "mosaic"+hex.EncodeToString(sum[:6]), filepath.Join(dir, id+"-mosaic.jpg")
	if tags, err := s.ImageTags(id); err == nil && tags["Primary"] == tag && safefs.Readable(out) {
		return
	}
	os.MkdirAll(dir, 0o755)
	if err := mosaic.Compose(posters, out); err != nil {
		log.Info("collections: no poster made", "id", id, "error", err)
		return
	}
	s.SetImage(id, "Primary", out, tag, 0)
	s.SetItemValue(id, "art:mosaic", "1")
	log.Info("collections: poster made from members", "id", id, "posters", len(posters))
}

func (h ContainerHandler) refreshPoster(id string) { memberPoster(h.Store, h.ImageDir, id, h.Log) }

// franchisePoster is the four-poster mosaic every made collection gets.
func (h CollectionSuggestHandler) franchisePoster(id string) {
	memberPoster(h.Store, h.imageDir(), id, h.Log)
}

// PosterAll gives every collection that has no poster one, at startup.
func (h ContainerHandler) PosterAll() {
	for _, id := range h.Store.PosterlessCollections() {
		h.refreshPoster(id)
	}
}

// keepRoomsApart puts collections in the room their titles are from, and makes the pictures
// again that showed a title of the other.
func (h CollectionSuggestHandler) keepRoomsApart() {
	redraw, err := h.Store.KeepRoomsApart()
	if err != nil {
		h.Log.Warn("collections: the rooms could not be told apart", "error", err)
	}
	for _, id := range redraw {
		if ours, posters := h.Store.CollectionPosters(id); ours && len(posters) == 0 {
			h.Store.DropMadePoster(id)
			continue
		}
		h.franchisePoster(id)
	}
}

// collecting is held while collections are made: two passes at once would each make the one
// that the other had not filed yet.
var collecting, roomsChanging sync.Mutex

// RoomsChanged follows a change to which libraries are private. What each room's collections
// hold is put right now, not at the overnight pass.
func (h CollectionSuggestHandler) RoomsChanged() {
	roomsChanging.Lock()
	defer roomsChanging.Unlock()
	ctx, cancel := context.WithTimeout(background.Context(), 10*time.Minute)
	defer cancel()
	h.keepRoomsApart()
	h.FreshenSmart()
	h.ThemeCollections(ctx, 0)
	h.AutoCollections(ctx)
}
