package api

import (
	"context"
	"sort"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/wikidata"
)

// alsoWomen are the authors counted as women though AniList records no
// gender: the hand-kept list (CLAMP), and those Wikidata records as women.
// Wikidata is asked once per person — by AniList's id for them, then, for
// whoever it does not link, by exact name — and an answer is kept only when
// one came: a failed query leaves the person to be asked next time.
func (h CollectionSuggestHandler) alsoWomen(ctx context.Context, wd *wikidata.Client, credits map[int][]anilist.Credit) (map[int]bool, error) {
	out, err := h.Store.WomenStaff()
	if err != nil {
		return nil, err
	}
	people := map[int]string{}
	for _, c := range credits {
		for id, name := range anilist.Ungendered(c) {
			people[id] = name
		}
	}
	var todo []int
	for id := range people {
		if _, asked := h.Store.WikidataGender(id); !asked {
			todo = append(todo, id)
		}
	}
	sort.Ints(todo)
	for start := 0; start < len(todo) && ctx.Err() == nil; start += 150 {
		batch := todo[start:min(start+150, len(todo))]
		byID, err := wd.ByAniList(ctx, batch)
		if err != nil {
			h.Log.Warn("wikidata: not read", "err", err)
			break
		}
		var unlinked []int
		names := map[string][]int{}
		for _, id := range batch {
			if g, ok := byID[id]; ok && g != wikidata.Unknown {
				h.Store.SaveWikidataGender(id, string(g))
			} else {
				unlinked = append(unlinked, id)
				names[people[id]] = append(names[people[id]], id)
			}
		}
		if !h.askByName(ctx, wd, unlinked, people, names, byID) {
			break
		}
	}
	for id := range people {
		if g, _ := h.Store.WikidataGender(id); g == string(wikidata.Woman) {
			out[id] = true
		}
	}
	return out, nil
}

// askByName looks up by name, sixty at a time, the people Wikidata does not
// link to AniList or links with no gender; false when Wikidata stopped answering.
func (h CollectionSuggestHandler) askByName(ctx context.Context, wd *wikidata.Client, ids []int,
	people map[int]string, names map[string][]int, byID map[int]wikidata.Gender) bool {
	for start := 0; start < len(ids); start += 60 {
		batch := ids[start:min(start+60, len(ids))]
		list := make([]string, len(batch))
		for i, id := range batch {
			list[i] = people[id]
		}
		byName, err := wd.ByName(ctx, list)
		if err != nil {
			h.Log.Warn("wikidata: names not read", "err", err)
			return false
		}
		for _, id := range batch {
			answer := "absent"
			if g, ok := byID[id]; ok {
				answer = string(g)
			}
			// Two people AniList lists apart under one name: neither is known.
			if g, ok := byName[people[id]]; ok && len(names[people[id]]) == 1 {
				answer = string(g)
			}
			h.Store.SaveWikidataGender(id, answer)
		}
	}
	return true
}
