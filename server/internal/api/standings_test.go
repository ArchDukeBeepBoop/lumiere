package api

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"lumiere-server/internal/anilist"
)

func standingsServer(t *testing.T, failTrends bool) *anilist.Client {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body, _ := io.ReadAll(r.Body)
		if strings.Contains(string(body), "mediaTrends") {
			if failTrends {
				w.WriteHeader(http.StatusInternalServerError)
				return
			}
			fmt.Fprint(w, `{"data":{"Page":{"mediaTrends":[{"mediaId":1,"trending":40,"popularity":900}]}}}`)
			return
		}
		// Not the 1st of this month: on the 31st that is no longer within 30 days.
		began := time.Now().AddDate(0, 0, -10)
		fmt.Fprintf(w, `{"data":{"Page":{"media":[{"id":1,"popularity":1000,"format":"TV","status":"FINISHED","countryOfOrigin":"JP","averageScore":84},
			{"id":2,"popularity":300,"format":"TV","status":"RELEASING","countryOfOrigin":"JP","averageScore":70,"startDate":{"year":%d,"month":%d,"day":%d}}]}}}`,
			began.Year(), int(began.Month()), began.Day())
	}))
	t.Cleanup(srv.Close)
	return &anilist.Client{HTTP: srv.Client(), Endpoint: srv.URL}
}

func TestStandingsRead(t *testing.T) {
	s, h := twoRoomStore(t)
	show(s, "a", "A", "fMain")
	s.DB.Exec(`INSERT INTO item (id, type, name, series_id) VALUES ('a2', 'Season', '2', 'a')`)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES ('a','provider:AniList','1'),('a2','season:anilist','2')`)
	standings := &StandingsHandler{Store: s, Log: h.Log}

	// regression guard: no answer is not "nobody watches this".
	standings.Read(context.Background(), standingsServer(t, true), nil, time.Now())
	if raw, _ := s.Meta(metaStandingsRead); raw != "" {
		t.Error("a pass AniList cut short counts as the day's")
	}
	var n int
	if s.DB.QueryRow(`SELECT count(*) FROM standing`).Scan(&n); n != 0 {
		t.Error("figures saved from half an answer")
	}

	standings.Read(context.Background(), standingsServer(t, false), nil, time.Now())
	var month, overall, rating float64
	var status string
	s.DB.QueryRow(`SELECT s.month, s.overall, s.status, i.community_rating FROM standing s JOIN item i ON i.id = s.item_id`).
		Scan(&month, &overall, &status, &rating)
	// The new season, unknown a month ago, is where the 300 came from.
	if month != 300 || overall != 1000 || status != "RELEASING" || rating != 8.4 {
		t.Errorf("month %v overall %v status %q rating %v", month, overall, status, rating)
	}

	ask := func(tag string) *httptest.ResponseRecorder {
		r := httptest.NewRequest("GET", "/Lumiere/Facts", nil)
		r.Header.Set("If-None-Match", tag)
		w := httptest.NewRecorder()
		standings.Facts(w, r)
		return w
	}
	first := ask("")
	if first.Code != 200 || !strings.Contains(first.Body.String(), `"s":"airing"`) {
		t.Fatalf("%d %s", first.Code, first.Body)
	}
	tag := first.Header().Get("ETag")
	// regression: the apps sent it back without its quotes and were never recognised.
	for _, held := range []string{tag, strings.Trim(tag, `"`), "W/" + tag, `"other", ` + tag} {
		if again := ask(held); again.Code != http.StatusNotModified || again.Body.Len() != 0 {
			t.Errorf("sent again to a client that has %s: %d", held, again.Code)
		}
	}
	for _, other := range []string{"", `""`, `"other"`} {
		if again := ask(other); again.Code != http.StatusOK {
			t.Errorf("told a client holding %q it was up to date: %d", other, again.Code)
		}
	}
}

// regression: a 2021 show AniList had no figure for a month ago was ranked as
// if all 35,325 who list it had arrived this month (2026-12-24).
func TestRegressionAGapInThePastIsNotAWaveOfNewViewers(t *testing.T) {
	now := time.Date(2026, 12, 24, 0, 0, 0, 0, time.UTC)
	old := anilist.Entry{ID: 1, Popularity: 35325, Status: "FINISHED", Started: now.AddDate(-5, 0, 0)}
	fresh := anilist.Entry{ID: 1, Popularity: 5000, Status: "RELEASING", Started: now.AddDate(0, 0, -10)}
	none := map[int]anilist.Trend{}
	at := func(n int) map[int]anilist.Trend { return map[int]anilist.Trend{1: {Popularity: n}} }
	for _, c := range []struct {
		name          string
		e             anilist.Entry
		monthAgo, ago map[int]anilist.Trend
		month, year   float64
	}{
		{"no month: a twelfth of the year", old, none, at(34125), 100, 1200},
		{"no year: twelve of the month", old, at(35225), none, 100, 1200},
		{"neither: unknown", old, none, none, 0, 0},
		{"both", old, at(35325), at(35000), 0, 325},
		{"aired this month: everyone is new", fresh, none, none, 5000, 5000},
	} {
		if month, year := gained(c.e, c.monthAgo, c.ago, now); month != c.month || year != c.year {
			t.Errorf("%s: %v, %v", c.name, month, year)
		}
	}
}
