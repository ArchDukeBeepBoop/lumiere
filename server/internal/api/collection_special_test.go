package api

import (
	"context"
	"fmt"
	"net/http"
	"net/http/httptest"
	"testing"
	"time"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/store"
)

func themeBySlug(themes []store.Theme, slug string) store.Theme {
	for _, t := range themes {
		if t.Slug == slug {
			return t
		}
	}
	return store.Theme{}
}

// Top 100 Anime Openings ranks by AniList popularity, TV formats only, and
// counts its hundred inside the room (2026-12-21).
func TestTheOpeningsCollectionRanksByPopularityRoomByRoom(t *testing.T) {
	s, _ := twoRoomStore(t)
	show(s, "a", "Big Show", "fMain")
	show(s, "b", "Small Show", "fMain")
	show(s, "m", "A Film", "fMain")
	show(s, "p", "Room Show", "fPriv")
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('a','provider:AniList','1'),('b','provider:AniList','2'),('m','provider:AniList','3'),('p','provider:AniList','4')`)
	s.SaveAniListPopularity(map[int]store.Popularity{
		1: {Popularity: 900, Format: "TV"}, 2: {Popularity: 100, Format: "ONA"},
		3: {Popularity: 5000, Format: "MOVIE"}, 4: {Popularity: 9999, Format: "TV"}}, time.Now())
	theme := themeBySlug(store.DefaultThemes, "top-openings")
	rooms := s.LibraryRooms([]string{"vPriv"})
	got, _ := roomMembers(s, theme, false, rooms)
	if len(got) != 2 || got[0] != "a" || got[1] != "b" {
		t.Fatalf("main room openings: %v", got)
	}
	theme.Limit = 1
	if got, _ := roomMembers(s, theme, false, rooms); len(got) != 1 || got[0] != "a" {
		t.Fatalf("limit counts within the room: %v", got)
	}
}

// regression (no answer is not nothing): a popularity read cut short keeps
// the last good ranking rather than saving a partial one.
func TestRegressionAPopularityReadCutShortKeepsTheLastRanking(t *testing.T) {
	s, h := twoRoomStore(t)
	before := map[int]store.Popularity{1: {Popularity: 900, Format: "TV"}}
	s.SaveAniListPopularity(before, time.Now().Add(-30*24*time.Hour))
	calls := 0
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		calls++
		if calls > 1 {
			w.WriteHeader(http.StatusInternalServerError)
			fmt.Fprint(w, `{"errors":[{"message":"down"}]}`)
			return
		}
		fmt.Fprint(w, `{"data":{"Page":{"media":[{"id":1,"popularity":5,"format":"TV"}]}}}`)
	}))
	defer srv.Close()
	client := &anilist.Client{HTTP: srv.Client(), Endpoint: srv.URL}
	matched := map[int][]string{}
	for i := 1; i <= 60; i++ {
		matched[i] = []string{fmt.Sprint(i)}
	}
	h.refreshPopularity(context.Background(), client, matched, time.Now())
	got, _ := s.AniListPopularity()
	if got[1].Popularity != 900 {
		t.Fatalf("a partial read replaced the ranking: %v", got)
	}
}

// Binge-Worthy: short, finished, well rated; the winter collection is anime.
func TestBingeAndWinterCollections(t *testing.T) {
	s, _ := twoRoomStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id, community_rating) VALUES ('good','Series','Good',1,'fMain',8.4),('long','Series','Long',1,'fMain',9.0),('meh','Series','Meh',1,'fMain',6.0)`)
	add := func(series string, n int) {
		for i := 0; i < n; i++ {
			s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, series_id, parent_index_number, premiere_date) VALUES (?, 'Episode', 'e', 0, ?, 1, '2020-01-01')`, fmt.Sprintf("%s%d", series, i), series)
		}
	}
	add("good", 12)
	add("long", 200)
	add("meh", 12)
	rooms := s.LibraryRooms([]string{"vPriv"})
	got, _ := roomMembers(s, themeBySlug(store.DefaultThemes, "bingeable"), false, rooms)
	if len(got) != 1 || got[0] != "good" {
		t.Fatalf("binge-worthy: %v", got)
	}
	winter := themeBySlug(store.DefaultThemes, "winter-holidays")
	if len(winter.Genres) != 1 || winter.Genres[0] != "Animation" || winter.Rule != "" {
		t.Fatalf("winter is anime, by keywords: %+v", winter)
	}
}

// A theme someone adds can't borrow a rule.
func TestACustomThemeCannotCarryARule(t *testing.T) {
	s, _ := twoRoomStore(t)
	s.SaveThemes([]store.Theme{{Slug: "mine", Name: "Mine", Custom: true, Enabled: true, Rule: store.RuleBinge, Limit: 5}})
	themes, _ := s.ThemesFor(false)
	if got := themeBySlug(themes, "mine"); got.Rule != "" || got.Limit != 0 {
		t.Fatalf("custom rule kept: %+v", got)
	}
}
