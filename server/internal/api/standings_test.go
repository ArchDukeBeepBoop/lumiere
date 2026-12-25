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
		fmt.Fprint(w, `{"data":{"Page":{"media":[{"id":1,"popularity":1000,"format":"TV","status":"FINISHED","countryOfOrigin":"JP","averageScore":84},
			{"id":2,"popularity":300,"format":"TV","status":"RELEASING","countryOfOrigin":"JP","averageScore":70}]}}}`)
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
	if again := ask(first.Header().Get("ETag")); again.Code != http.StatusNotModified || again.Body.Len() != 0 {
		t.Errorf("sent again to a client that has it: %d", again.Code)
	}
}
