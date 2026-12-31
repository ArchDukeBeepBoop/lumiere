package api

import (
	"fmt"
	"net/http"
	"sort"
	"strings"

	"lumiere-server/internal/store"
)

// Ideas for smart collections, made from what this library holds — the way
// Netflix names its micro-genres from a template ("Japanese Science
// Fiction") and offers only the ones with enough titles behind them.

// minIdea and maxIdea bound what is offered: fewer than eight is a list,
// not a shelf, and more than 150 is a library again ("Japanese Animation",
// 500 titles, says nothing the Anime library does not).
const (
	minIdea = 8
	maxIdea = 150
)

// demonyms name a country as an adjective, for idea names. A country not
// here is offered by its code's name in the app instead, as "Films from …".
var demonyms = map[string]string{
	"JP": "Japanese", "KR": "Korean", "US": "American", "GB": "British", "FR": "French",
	"CN": "Chinese", "HK": "Hong Kong", "TW": "Taiwanese", "IN": "Indian", "ES": "Spanish",
	"IT": "Italian", "DE": "German", "TH": "Thai", "MX": "Mexican", "CA": "Canadian",
	"AU": "Australian", "SE": "Swedish", "DK": "Danish", "NO": "Norwegian", "RU": "Russian",
	"BR": "Brazilian", "IE": "Irish", "NZ": "New Zealand", "BE": "Belgian", "AR": "Argentine",
}

type smartIdea struct {
	Name  string
	Rules store.SmartRules
	Count int
}

// SmartIdeas is GET /Lumiere/SmartCollections/Ideas.
func (h CollectionSuggestHandler) SmartIdeas(w http.ResponseWriter, r *http.Request) {
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the libraries"})
		return
	}
	taken, err := h.collectionNames()
	if unread(w, h.Log, err) {
		return
	}
	if inRoom(r) {
		writeJSON(w, http.StatusOK, map[string]any{"Items": h.roomIdeas(rooms, taken)})
		return
	}
	ideas := []smartIdea{}
	offer := func(name string, rules ...store.SmartRule) {
		if taken[strings.ToLower(name)] {
			return
		}
		set := store.SmartRules{Rules: rules}
		members, err := h.Store.SmartMembers(set, &rooms)
		if err == nil && len(members) >= minIdea && len(members) <= maxIdea {
			ideas = append(ideas, smartIdea{name, set, len(members)})
		}
	}
	genres, err := h.topValues(rooms, false, "genre", 14)
	if unread(w, h.Log, err) {
		return
	}
	countries, err := h.topValues(rooms, false, "country", 8)
	if unread(w, h.Log, err) {
		return
	}
	for _, country := range countries {
		adjective, ok := demonyms[country]
		if !ok {
			continue
		}
		for _, genre := range genres {
			offer(adjective+" "+genre, store.SmartRule{Field: "country", Op: "is", Value: country},
				store.SmartRule{Field: "genre", Op: "is", Value: genre})
		}
	}
	for decade := 1960; decade <= 2010; decade += 10 {
		for _, genre := range genres[:min(6, len(genres))] {
			label := fmt.Sprintf("%02ds", decade%100)
			if decade >= 2000 {
				label = fmt.Sprintf("%ds", decade)
			}
			offer(label+" "+genre,
				store.SmartRule{Field: "year", Op: "≥", Value: fmt.Sprint(decade)},
				store.SmartRule{Field: "year", Op: "≤", Value: fmt.Sprint(decade + 9)},
				store.SmartRule{Field: "genre", Op: "is", Value: genre})
		}
	}
	offer("Highly Rated, Not Yet Watched", store.SmartRule{Field: "rating", Op: "≥", Value: "8"},
		store.SmartRule{Field: "watched", Op: "is", Value: "false"})
	offer("Under 90 Minutes", store.SmartRule{Field: "type", Op: "is", Value: "Movie"},
		store.SmartRule{Field: "runtime", Op: "≤", Value: "90"})
	offer("Added This Month", store.SmartRule{Field: "added", Op: "within days", Value: "30"})
	// The more specific first, within the bounds: a 40-title shelf is a
	// discovery, a 140-title one is closer to a browse.
	sort.Slice(ideas, func(i, j int) bool { return ideas[i].Count < ideas[j].Count })
	writeJSON(w, http.StatusOK, map[string]any{"Items": ideas[:min(30, len(ideas))]})
}

// SmartChoices is GET /Lumiere/SmartCollections/Choices[?Room=private]: what each field
// can be set to, from what one room actually holds. A tag or a studio only the private
// libraries have names them as surely as a title does.
func (h CollectionSuggestHandler) SmartChoices(w http.ResponseWriter, r *http.Request) {
	type library struct{ Id, Name string }
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read the libraries"})
		return
	}
	private := inRoom(r)
	inside := map[string]bool{}
	for folder, view := range rooms.View {
		inside[view] = inside[view] || rooms.In(folder, private)
	}
	libraries := []library{}
	libs, err := h.Store.ListLibraries()
	if unread(w, h.Log, err) {
		return
	}
	for _, l := range libs {
		if l.Kind != "music" && l.Kind != "boxsets" && l.Kind != "playlists" && inside[l.ID] {
			libraries = append(libraries, library{l.ID, l.Name})
		}
	}
	out := map[string]any{"Fields": store.SmartFields, "Libraries": libraries}
	for _, list := range []struct {
		name, kind string
		limit      int
	}{{"Genres", "genre", 80}, {"Countries", "country", 80}, {"Keywords", "tag", 400}, {"Studios", "studio", 200}} {
		values, err := h.topValues(rooms, private, list.kind, list.limit)
		if unread(w, h.Log, err) {
			return
		}
		out[list.name] = values
	}
	writeJSON(w, http.StatusOK, out)
}

// topValues is a value kind's most common values on one room's films and shows.
func (h CollectionSuggestHandler) topValues(rooms store.LibraryRooms, private bool, kind string, limit int) ([]string, error) {
	room, args := rooms.Clause("i.library_id", private)
	rows, err := h.Store.DB.Query(`SELECT v.value FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE v.kind = ? AND i.type IN ('Movie', 'Series') AND `+room+`
		GROUP BY v.value ORDER BY count(*) DESC LIMIT ?`, append(append([]any{kind}, args...), limit)...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []string{}
	for rows.Next() {
		var v string
		if err := rows.Scan(&v); err != nil {
			return nil, err
		}
		out = append(out, v)
	}
	return out, rows.Err()
}
