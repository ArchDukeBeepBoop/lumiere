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
func (h CollectionSuggestHandler) womenCreators(ctx context.Context, client *anilist.Client, wd *wikidata.Client,
	rooms store.LibraryRooms, matched map[int][]string) (made, changed int) {
	if !h.Store.WomenCreatorsOn() {
		for _, room := range []string{"library", "room"} {
			if id, err := h.Store.CollectionWithValue(womenMarker, room); err == nil && id != "" {
				h.Store.DeleteContainer(id)
				changed++
			}
		}
		return 0, changed
	}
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
	also, err := h.alsoWomen(ctx, wd, credits)
	if err != nil {
		h.Log.Error("women creators: the list of authors could not be read", "error", err)
		return
	}
	shelves := WomenShelves(credits, matched, also)
	for _, private := range []bool{false, true} {
		var inRoom []store.Shelf
		for _, s := range shelves {
			var ids []string
			for _, id := range s.Ids {
				lib := h.Store.ItemLibrary(id)
				if in, known := rooms.Room(lib); known && in == private && !rooms.Excluded[lib] {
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
	existing, err := h.Store.CollectionWithValue(womenMarker, room)
	if err != nil {
		return 0, 0
	}
	if len(members) == 0 {
		if existing != "" {
			h.Store.DeleteContainer(existing)
			return 0, 1
		}
		return 0, 0
	}
	if existing != "" {
		a, r, err := h.Store.SyncLinks(existing, members)
		if err != nil {
			return 0, 0
		}
		h.Store.OrderLinks(existing, members)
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
	h.Store.OrderLinks(id, members)
	h.Store.SetShelves(id, shelves)
	h.franchisePoster(id)
	return 1, 0
}

// CollectionShelves is GET /Lumiere/CollectionShelves/{id}: the named rows
// a collection's members sit in, in order — empty for a collection that
// leaves its rows to the app — and whether its own order is a ranking.
func (h CollectionSuggestHandler) CollectionShelves(w http.ResponseWriter, r *http.Request) {
	id := store.NormalizeID(r.PathValue("id"))
	shelves, err := h.Store.Shelves(id)
	if unread(w, h.Log, err) {
		return
	}
	theme, err := h.Store.ItemValue(id, "theme")
	if unread(w, h.Log, err) {
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Shelves": shelves, "Ranked": store.RankedTheme(theme)})
}
