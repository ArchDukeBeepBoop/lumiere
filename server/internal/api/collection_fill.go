package api

import (
	"context"
	"lumiere-server/internal/background"
	"lumiere-server/internal/media"
	"net/http"
	"time"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// Filling collections from the film series they stand for, and keeping the
// movie-database answers fresh so no one waits on them.
//
// 41 collections arrived from Jellyfin with a movie-database series id and
// nothing in them. The series' film list is exactly what they should hold,
// matched to this library by each film's own movie-database id. Only films that
// are here are added. The one thing taken out is a show whose number is one of the
// films': the movie database numbers the two separately.

// FillFromSeries adds, to every collection with a series id, the films of
// that series this library has and the collection lacks. Returns how many.
func (h CollectionSuggestHandler) FillFromSeries(ctx context.Context, refresh bool) int {
	h.identifyEmpty(ctx)
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		return 0
	}
	series := h.lookUp(ctx, h.seriesOfCollections(), refresh)
	added := 0
	for _, c := range h.Store.CollectionsWithSeries() {
		info, ok := series[c.TmdbID]
		if !ok {
			continue
		}
		// A film stays in its own room: a private one in the main room's collection is
		// in its count and its picture, whatever hides the name.
		private := rooms.In(h.Store.ItemLibrary(c.ID), true)
		var ids, numbers []string
		for _, part := range info.Parts {
			numbers = append(numbers, part.ID)
			here, _ := h.Store.FilmsWithTmdb(part.ID)
			for _, id := range here {
				if is, known := rooms.Room(h.Store.ItemLibrary(id)); known && is == private {
					ids = append(ids, id)
				}
			}
		}
		if gone, err := h.Store.DropShowsNumberedLike(c.ID, numbers); err == nil && gone > 0 {
			h.Log.Info("collections: shows sharing a film's number taken out", "collection", c.ID, "shows", gone)
			h.franchisePoster(c.ID)
		}
		n, err := h.Store.AddMissingLinks(c.ID, ids)
		if err == nil && n > 0 {
			added += n
			h.Log.Info("collections: filled from film series", "collection", c.ID, "added", n)
		}
	}
	return added
}

func (h CollectionSuggestHandler) seriesOfCollections() []store.TmdbGroup {
	var groups []store.TmdbGroup
	for _, c := range h.Store.CollectionsWithSeries() {
		groups = append(groups, store.TmdbGroup{TmdbID: c.TmdbID})
	}
	g, err := h.Store.TmdbGroups()
	if err != nil {
		h.Log.Warn("collections: film series could not be read", "error", err)
	}
	return append(groups, g...)
}

// KeepFresh refreshes every cached series overnight — names, film lists,
// what is missing — then fills collections from them. The first pass runs a
// few minutes after start, so the first suggestion scan of the day is
// instant rather than a minute of lookups.
func (h CollectionSuggestHandler) KeepFresh() {
	background.Go("collection fill", func() {
		if !background.Sleep(3 * time.Minute) {
			return
		}
		for {
			// Long enough for a rebuilt library's whole keyword backlog — see
			// ThemeCollections — and still bounded.
			ctx, cancel := context.WithTimeout(context.Background(), 40*time.Minute)
			if pictured, err := h.Store.InheritContainerArt(); err == nil && pictured > 0 {
				h.Log.Info("folders pictured by their first video", "count", pictured)
			}
			h.Store.MergeSplitShows(h.Log)
			h.keepRoomsApart()
			// Artwork a newer picture replaced, cleared. See media.SweepOrphanArt.
			media.SweepOrphanArt(h.Store.DB, h.imageDir(), h.Log)
			n := h.FillFromSeries(ctx, true)
			made, adopted := h.AutoCollections(ctx)
			themed, _ := h.ThemeCollections(ctx, 4000)
			made += themed
			franchised, _ := h.AniListFranchises(ctx, 4000)
			made += franchised
			cancel()
			h.Log.Info("collections: overnight refresh", "filled", n, "made", made, "adopted", adopted)
			if !background.Sleep(24 * time.Hour) {
				return
			}
		}
	})
}

// identifyEmpty gives an empty collection with no series id one, by looking
// its name up — "Predator Collection" is the movie database's "Predator
// Collection". Exact names only; see metadata.SearchCollection. Asked once
// per collection: a name with no match is remembered as such.
func (h CollectionSuggestHandler) identifyEmpty(ctx context.Context) {
	token := metadata.ReadToken(h.DataDir)
	if token == "" {
		return
	}
	tmdb := metadata.NewTMDB(token)
	for _, c := range h.Store.EmptyCollectionsWithoutSeries() {
		id, err := tmdb.SearchCollection(ctx, c.Name)
		if err != nil {
			return
		}
		if id == "" {
			h.Store.SetItemValue(c.ID, "tmdb_collection:searched", "1")
			continue
		}
		h.Store.SetItemValue(c.ID, "tmdb_collection", id)
		h.Log.Info("collections: found its film series by name", "collection", c.ID, "tmdb", id)
	}
}

// Fill is POST /Lumiere/Collections/Fill — the overnight pass, now, for the
// Library Health button beside "Collections with nothing in them".
func (h CollectionSuggestHandler) Fill(w http.ResponseWriter, r *http.Request) {
	if _, err := h.Store.LibraryRooms(); unread(w, h.Log, err) {
		return
	}
	ctx, cancel := context.WithTimeout(r.Context(), 3*time.Minute)
	defer cancel()
	n := h.FillFromSeries(ctx, false)
	h.Log.Info("collections: filled on request", "added", n)
	writeJSON(w, http.StatusOK, map[string]int{"Added": n})
}
