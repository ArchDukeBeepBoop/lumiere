package api

import (
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"

	"lumiere-server/internal/jellyfin"
	"lumiere-server/internal/store"
)

// known is every title's facts, worked out again once they are old and something has changed.
func (h *StandingsHandler) known() (store.Facts, error) {
	h.facts.mu.Lock()
	defer h.facts.mu.Unlock()
	return h.facts.read(h.Store)
}

// Titles is GET /Lumiere/Libraries/{id}/Titles: a library's titles by the filter and the order the
// Mac has, for the apps that keep no copy of it (level 27). One library, so one room.
func (h *StandingsHandler) Titles(w http.ResponseWriter, r *http.Request) {
	titles, ok := h.shelf(w, r)
	if !ok {
		return
	}
	get := caseInsensitive(r.URL.Query())
	filter := shelfFilter(r.URL.Query())
	kept := titles[:0]
	for _, t := range titles {
		if filter.Keeps(t) {
			kept = append(kept, t)
		}
	}
	store.Arrange(kept, store.ShelfOrder(get("SortBy")))
	start := min(max(atoiOr(get("StartIndex"), 0), 0), len(kept))
	page := kept[start:]
	if limit := atoiOr(get("Limit"), 0); limit > 0 {
		page = page[:min(limit, len(page))]
	}
	ids, place := make([]string, len(page)), map[string]int{}
	for i, t := range page {
		ids[i], place[t.ID] = t.ID, i
	}
	out := make([]jellyfin.BaseItem, 0, len(page))
	if len(ids) > 0 {
		items, _, err := h.Store.Items(store.Query{IDs: ids})
		if unread(w, h.Log, err) {
			return
		}
		inOrder := make([]*store.Item, len(page))
		for i := range items {
			inOrder[place[items[i].ID]] = &items[i]
		}
		for _, it := range inOrder {
			if it != nil {
				out = append(out, ToWire(*it, h.Identity.ServerID))
			}
		}
	}
	writeJSON(w, http.StatusOK, jellyfin.ItemsResponse{Items: out, TotalRecordCount: len(kept), StartIndex: start})
}

// Choices is GET /Lumiere/Libraries/{id}/Choices: what that filter can be set to there.
func (h *StandingsHandler) Choices(w http.ResponseWriter, r *http.Request) {
	if titles, ok := h.shelf(w, r); ok {
		writeJSON(w, http.StatusOK, store.ShelfChoices(titles))
	}
}

func (h *StandingsHandler) shelf(w http.ResponseWriter, r *http.Request) ([]*store.ShelfTitle, bool) {
	facts, err := h.known()
	if unread(w, h.Log, err) {
		return nil, false
	}
	titles, err := h.Store.Shelf(store.NormalizeID(r.PathValue("id")), facts)
	if unread(w, h.Log, err) {
		return nil, false
	}
	return titles, true
}

func shelfFilter(v url.Values) store.ShelfFilter {
	get := caseInsensitive(v)
	list := func(key string) []string { return splitOn(get(key), "|") }
	rating, _ := strconv.ParseFloat(get("MinRating"), 64)
	return store.ShelfFilter{
		Genres: list("Genres"), Tags: list("Tags"), Audio: list("Audio"), Subtitles: list("Subtitles"), Studios: list("Studios"),
		Years: list("Years"), Quarters: list("Quarters"), Formats: list("Formats"), Statuses: list("Statuses"), Languages: list("Languages"),
		Countries: list("Countries"), Qualities: list("Qualities"), MinRating: rating, Watch: get("Watch"), Length: get("Length"),
		Favourites: strings.EqualFold(get("Favourites"), "true"), Incomplete: strings.EqualFold(get("Incomplete"), "true"),
		NameFrom: strings.TrimSpace(get("NameFrom")), Named: get("Named"),
	}
}

// read answers from what was worked out before while that still stands.
func (c *factsCache) read(s *store.Store) (store.Facts, error) {
	change, err := s.LatestChange()
	if err != nil {
		return store.Facts{}, err
	}
	if c.held.Items == nil || (time.Since(c.at) > factsFor && change != c.change) {
		facts, err := s.Facts()
		if err != nil {
			return store.Facts{}, err
		}
		c.held, c.body, c.at, c.change = facts, nil, time.Now(), change
	}
	return c.held, nil
}
