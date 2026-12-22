package api

import (
	"context"
	"net/http"
	"sort"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/store"
	"lumiere-server/internal/wikidata"
)

// Anime by women authors and mangaka: one collection, a row for each woman,
// from AniList's credits — "Original Creator" or "Original Story", gender as
// AniList records it. Made room by room like the franchises, kept in step,
// and taken away when switched off (store.MetaWomenCreators).

const womenCollectionName = "Anime by Women Creators"
const womenCollectionOverview = "Anime written or created by women — mangaka and novelists — with a row for each, from AniList's credits."

// womenMarker marks the collection, "library" or "room".
const womenMarker = "women_creators"

// WomenShelves groups matched titles by the women who wrote them: the most
// titles first, then by name. A title with no woman credited is in none.
func WomenShelves(credits map[int][]anilist.Credit, matched map[int][]string, alsoWomen map[int]bool) []store.Shelf {
	byName := map[string][]string{}
	for id, items := range matched {
		if women := anilist.WomenAuthors(credits[id], alsoWomen); len(women) > 0 {
			name := anilist.ShelfName(women)
			byName[name] = append(byName[name], items...)
		}
	}
	out := make([]store.Shelf, 0, len(byName))
	for name, ids := range byName {
		sort.Strings(ids)
		out = append(out, store.Shelf{Name: name, Ids: ids})
	}
	sort.Slice(out, func(i, j int) bool {
		if len(out[i].Ids) != len(out[j].Ids) {
			return len(out[i].Ids) > len(out[j].Ids)
		}
		return out[i].Name < out[j].Name
	})
	return out
}

// womenCreators runs inside the AniList pass, on its client and its lock.
func (h CollectionSuggestHandler) womenCreators(ctx context.Context, client *anilist.Client, wd *wikidata.Client) (made, changed int) {
	rooms := h.Store.LibraryRooms(h.privateViews())
	if !h.Store.WomenCreatorsOn() {
		for _, room := range []string{"library", "room"} {
			if id := h.Store.CollectionWithValue(womenMarker, room); id != "" {
				h.Store.DeleteContainer(id)
				changed++
			}
		}
		return 0, changed
	}
	matched := h.Store.MatchedShowsAndFilms()
	var todo []int
	for id := range matched {
		if _, asked := h.Store.AniListCredits(id); !asked {
			todo = append(todo, id)
		}
	}
	sort.Ints(todo)
	for start := 0; start < len(todo) && ctx.Err() == nil; start += 50 {
		batch := todo[start:min(start+50, len(todo))]
		got, err := client.Credits(ctx, batch)
		if err != nil {
			// No answer is not "no women": what was never asked stays unasked.
			h.Log.Warn("anilist: credits not read", "err", err)
			break
		}
		for id, credits := range got {
			h.Store.SaveAniListCredits(id, credits)
		}
	}
	credits := map[int][]anilist.Credit{}
	for id := range matched {
		if c, ok := h.Store.AniListCredits(id); ok {
			credits[id] = c
		}
	}
	shelves := WomenShelves(credits, matched, h.alsoWomen(ctx, wd, credits))
	for _, private := range []bool{false, true} {
		var inRoom []store.Shelf
		for _, s := range shelves {
			var ids []string
			for _, id := range s.Ids {
				if lib := h.Store.ItemLibrary(id); !rooms.Excluded[lib] && rooms.Private[lib] == private {
					ids = append(ids, id)
				}
			}
			if len(ids) > 0 {
				inRoom = append(inRoom, store.Shelf{Name: s.Name, Ids: ids})
			}
		}
		m, c := h.keepWomen(private, inRoom)
		made += m
		changed += c
	}
	return made, changed
}

func (h CollectionSuggestHandler) keepWomen(private bool, shelves []store.Shelf) (made, changed int) {
	room := "library"
	if private {
		room = "room"
	}
	var members []string
	for _, s := range shelves {
		members = append(members, s.Ids...)
	}
	existing := h.Store.CollectionWithValue(womenMarker, room)
	if len(members) == 0 {
		if existing != "" {
			h.Store.DeleteContainer(existing)
			return 0, 1
		}
		return 0, 0
	}
	if existing != "" {
		a, r := h.Store.SyncLinks(existing, members)
		h.Store.SetLinkOrder(existing, members)
		h.Store.SetShelves(existing, shelves)
		if a+r > 0 {
			h.franchisePoster(existing)
			return 0, 1
		}
		return 0, 0
	}
	library := ""
	if private {
		library = h.Store.ItemLibrary(members[0])
	}
	id, err := h.Store.CreateCollectionIn(womenCollectionName, library, members)
	if err != nil {
		h.Log.Warn("collections: anime by women not made", "err", err)
		return 0, 0
	}
	h.Store.SetItemValue(id, womenMarker, room)
	h.Store.DB.Exec(`UPDATE item SET overview = ? WHERE id = ?`, womenCollectionOverview, id)
	h.Store.SetLinkOrder(id, members)
	h.Store.SetShelves(id, shelves)
	h.franchisePoster(id)
	return 1, 0
}

// CollectionShelves is GET /Lumiere/CollectionShelves/{id}: the named rows
// a collection's members sit in, in order — empty for a collection that
// leaves its rows to the app — and whether its own order is a ranking.
func (h CollectionSuggestHandler) CollectionShelves(w http.ResponseWriter, r *http.Request) {
	id := store.NormalizeID(r.PathValue("id"))
	shelves := h.Store.Shelves(id)
	if shelves == nil {
		shelves = []store.Shelf{}
	}
	writeJSON(w, http.StatusOK, map[string]any{"Shelves": shelves, "Ranked": store.RankedTheme(h.Store.ItemValue(id, "theme"))})
}
