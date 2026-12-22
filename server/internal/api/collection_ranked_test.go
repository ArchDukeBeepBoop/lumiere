package api

import (
	"context"
	"encoding/json"
	"net/http/httptest"
	"testing"
	"time"

	"lumiere-server/internal/store"
)

func openingsFixture(t *testing.T) (*store.Store, CollectionSuggestHandler, store.LibraryRooms) {
	s, h := twoRoomStore(t)
	for _, id := range []string{"a", "b", "c"} {
		show(s, id, "Show "+id, "fMain")
	}
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('a','provider:AniList','1'),('b','provider:AniList','2'),('c','provider:AniList','3')`)
	rank(s, 900, 500, 100)
	s.SaveThemesFor(false, []store.Theme{enabled("top-openings")})
	h.ThemeCollections(context.Background(), 0)
	return s, h, s.LibraryRooms([]string{"vPriv"})
}

func enabled(slug string) store.Theme {
	theme := themeBySlug(store.DefaultThemes, slug)
	theme.Enabled = true
	return theme
}

func rank(s *store.Store, a, b, c int) {
	s.SaveAniListPopularity(map[int]store.Popularity{1: {Popularity: a, Format: "TV"},
		2: {Popularity: b, Format: "TV"}, 3: {Popularity: c, Format: "TV"}}, time.Now())
}

func members(s *store.Store, id string) (out string) {
	rows, _ := s.DB.Query(`SELECT child_id FROM link WHERE parent_id = ? ORDER BY position`, id)
	defer rows.Close()
	for rows.Next() {
		var m string
		rows.Scan(&m)
		out += m
	}
	return out
}

// regression: with AniList's ranking unreadable, Top 100 Anime Openings found
// no titles and the pass deleted the collection, artwork and all.
func TestRegressionAnUnreadableRankingKeepsItsCollection(t *testing.T) {
	s, h, rooms := openingsFixture(t)
	id := s.ThemeCollectionFor("top-openings", false, rooms)
	if id == "" {
		t.Fatal("no collection was made")
	}
	s.SetMeta("anilist_popularity", "")
	h.ThemeCollections(context.Background(), 0)
	if s.ThemeCollectionFor("top-openings", false, rooms) != id {
		t.Fatal("a failed read deleted the collection")
	}
}

// regression: a ranked collection kept the order it was first made in, and
// the app was never told that order was a ranking.
func TestRegressionARankedCollectionFollowsItsRanking(t *testing.T) {
	s, h, rooms := openingsFixture(t)
	id := s.ThemeCollectionFor("top-openings", false, rooms)
	if got := members(s, id); got != "abc" {
		t.Fatalf("first order %q", got)
	}
	rank(s, 100, 500, 900)
	h.ThemeCollections(context.Background(), 0)
	if got := members(s, id); got != "cba" {
		t.Fatalf("the ranking changed and the collection did not: %q", got)
	}
	r := httptest.NewRequest("GET", "/Lumiere/CollectionShelves/"+id, nil)
	r.SetPathValue("id", id)
	rec := httptest.NewRecorder()
	h.CollectionShelves(rec, r)
	var answer struct{ Ranked bool }
	if json.NewDecoder(rec.Body).Decode(&answer); !answer.Ranked {
		t.Fatal("the app is not told this order is a ranking")
	}
}
