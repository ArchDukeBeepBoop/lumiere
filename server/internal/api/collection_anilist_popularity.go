package api

import (
	"context"
	"sort"
	"time"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/store"
)

// popularityEvery is how stale the openings ranking may grow; popularity
// moves slowly, and a full read is a few dozen requests.
const popularityEvery = 7 * 24 * time.Hour

// refreshPopularity re-reads AniList popularity for every matched entry, for
// the Top 100 Anime Openings collection. Saved only when every page answered:
// a pass cut short keeps the last good ranking instead of a partial one.
func (h CollectionSuggestHandler) refreshPopularity(ctx context.Context, c *anilist.Client, matched map[int][]string, now time.Time) {
	if _, at := h.Store.AniListPopularity(); now.Sub(at) < popularityEvery {
		return
	}
	ids := make([]int, 0, len(matched))
	for id := range matched {
		ids = append(ids, id)
	}
	sort.Ints(ids)
	entries := map[int]store.Popularity{}
	for start := 0; start < len(ids); start += 50 {
		got, err := c.Popularity(ctx, ids[start:min(start+50, len(ids))])
		if err != nil {
			h.Log.Info("anilist: popularity left as it was", "reason", err)
			return
		}
		for _, e := range got {
			entries[e.ID] = store.Popularity{Popularity: e.Popularity, Format: e.Format}
		}
	}
	if len(entries) == 0 {
		return
	}
	if err := h.Store.SaveAniListPopularity(entries, now); err != nil {
		h.Log.Warn("anilist: popularity not saved", "error", err)
		return
	}
	h.Log.Info("anilist: popularity read", "entries", len(entries))
}
