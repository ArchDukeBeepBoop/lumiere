package api

import (
	"fmt"
	"sort"
	"strings"

	"lumiere-server/internal/store"
)

// minRoomIdea is smaller than minIdea: the room's libraries are a fraction
// of the size, and a shelf of five from one studio is already a find.
const minRoomIdea = 5

// roomIdeas are smart collection ideas for the private room, worked out per
// private library. Every idea names its library, so what it makes is made
// inside that library and stays in the room (smartRoom). Most of the room is
// videos with only a length and a date, so length and recency carry as much
// as studio, genre and keyword do.
func (h CollectionSuggestHandler) roomIdeas(rooms store.LibraryRooms, taken map[string]bool) []smartIdea {
	type candidate struct {
		idea    smartIdea
		library string
		generic bool
	}
	var found []candidate
	for _, view := range rooms.PrivateViews() {
		var library string
		h.Store.DB.QueryRow(`SELECT name FROM item WHERE id = ?`, view).Scan(&library)
		in := store.SmartRule{Field: "library", Op: "is", Value: view}
		offer := func(name string, generic bool, rules ...store.SmartRule) {
			set := store.SmartRules{Rules: append([]store.SmartRule{in}, rules...)}
			members, err := h.Store.SmartMembers(set, nil)
			if err == nil && len(members) >= minRoomIdea && len(members) <= maxIdea {
				found = append(found, candidate{smartIdea{name, set, len(members)}, library, generic})
			}
		}
		studios := h.libraryValues("studio", view, 24)
		genres := h.libraryValues("genre", view, 12)
		for _, studio := range studios {
			offer(studio, false, store.SmartRule{Field: "studio", Op: "is", Value: studio})
		}
		for _, genre := range genres {
			offer(genre, false, store.SmartRule{Field: "genre", Op: "is", Value: genre})
		}
		for _, tag := range h.libraryValues("tag", view, 24) {
			offer(tag, false, store.SmartRule{Field: "keyword", Op: "is", Value: tag})
		}
		for _, studio := range studios[:min(5, len(studios))] {
			for _, genre := range genres[:min(6, len(genres))] {
				offer(studio+" "+genre, false, store.SmartRule{Field: "studio", Op: "is", Value: studio},
					store.SmartRule{Field: "genre", Op: "is", Value: genre})
			}
		}
		for decade := 1980; decade <= 2020; decade += 10 {
			offer(fmt.Sprintf("%ds", decade), true,
				store.SmartRule{Field: "year", Op: "≥", Value: fmt.Sprint(decade)},
				store.SmartRule{Field: "year", Op: "≤", Value: fmt.Sprint(decade + 9)})
		}
		offer("Not Yet Watched", true, store.SmartRule{Field: "watched", Op: "is", Value: "false"})
		offer("Favourites", true, store.SmartRule{Field: "favourite", Op: "is", Value: "true"})
		offer("Added This Month", true, store.SmartRule{Field: "added", Op: "within days", Value: "30"})
		offer("Under 20 Minutes", true, store.SmartRule{Field: "runtime", Op: "≤", Value: "20"})
		offer("Over an Hour", true, store.SmartRule{Field: "runtime", Op: "≥", Value: "60"})
	}
	// A name offered by two libraries, and every generic one, says which.
	seen := map[string]int{}
	for _, c := range found {
		seen[strings.ToLower(c.idea.Name)]++
	}
	ideas := []smartIdea{}
	for _, c := range found {
		if c.generic || seen[strings.ToLower(c.idea.Name)] > 1 {
			c.idea.Name += " · " + c.library
		}
		if !taken[strings.ToLower(c.idea.Name)] {
			ideas = append(ideas, c.idea)
		}
	}
	sort.SliceStable(ideas, func(i, j int) bool { return ideas[i].Count < ideas[j].Count })
	return ideas[:min(80, len(ideas))]
}

// collectionNames are the collections that exist, lowercased, so an idea is
// never offered twice.
func (h CollectionSuggestHandler) collectionNames() (map[string]bool, error) {
	taken := map[string]bool{}
	rows, err := h.Store.DB.Query(`SELECT lower(name) FROM item WHERE type = 'BoxSet'`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var n string
		if err := rows.Scan(&n); err != nil {
			return nil, err
		}
		taken[n] = true
	}
	return taken, rows.Err()
}

// libraryValues is a value kind's most common values within one library.
func (h CollectionSuggestHandler) libraryValues(kind, view string, limit int) []string {
	rows, err := h.Store.DB.Query(`SELECT v.value FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE v.kind = ? AND i.type IN ('Movie', 'Series', 'Video')
		AND i.library_id IN (SELECT folder_id FROM library_folder WHERE view_id = ?)
		GROUP BY v.value HAVING count(*) >= ? ORDER BY count(*) DESC LIMIT ?`, kind, view, minRoomIdea, limit)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var v string
		rows.Scan(&v)
		out = append(out, v)
	}
	return out
}
