package api

import (
	"encoding/json"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// regression: an Undo pressed after files were moved elsewhere put those back instead.
func TestRegressionAnUndoPutsBackItsOwnMoveAndNoOther(t *testing.T) {
	mux, root, add := moveFixture(t)
	show := filepath.Join(root, "Show")
	for _, season := range []string{"Season 1", "Season 2"} {
		touch(t, filepath.Join(show, season, "Show - S01E01.mkv.txt"))
	}
	stray := filepath.Join(show, "Season 2", "Show - S01E02.mkv")
	touch(t, stray)
	add("e1", "Episode", stray, "lib", false)
	rec := post(mux, "/Library/Health/MoveMisfiled", `{"Ids":["e1`+strings.Repeat("0", 30)+`"]}`)
	var moved struct{ Episodes, Move int }
	if json.Unmarshal(rec.Body.Bytes(), &moved); rec.Code != 200 || moved.Episodes != 1 || moved.Move == 0 {
		t.Fatalf("status %d: %s", rec.Code, rec.Body)
	}
	home := filepath.Join(show, "Season 1", "Show - S01E02.mkv")
	if !exists(home) {
		t.Fatal("the episode was not moved")
	}
	undo := func(body string) int { return post(mux, "/Library/Health/UndoMove", body).Code }
	number, _ := json.Marshal(map[string]int{"Move": moved.Move})
	other, _ := json.Marshal(map[string]int{"Move": moved.Move + 7})
	if code := undo(string(other)); code != http.StatusGone || !exists(home) {
		t.Errorf("another move's Undo answered %d", code)
	}
	if code := undo(string(number)); code != 200 || !exists(stray) {
		t.Errorf("its own Undo answered %d", code)
	}
	if code := undo(string(number)); code != http.StatusGone {
		t.Errorf("a second Undo answered %d", code)
	}
}

func TestHealthIsAskedByRoomAndByKind(t *testing.T) {
	mux, _, add := moveFixture(t)
	for _, id := range []string{"a1", "a2", "a3"} {
		add(id, "Video", "/m/"+id+".mkv", "lib", false)
	}
	get := func(target string, into any) {
		t.Helper()
		rec := httptest.NewRecorder()
		mux.ServeHTTP(rec, httptest.NewRequest("GET", target, nil))
		if err := json.Unmarshal(rec.Body.Bytes(), into); rec.Code != 200 || err != nil {
			t.Fatalf("%s: %d %v", target, rec.Code, err)
		}
	}
	type report struct{ Issues []store.HealthIssue }
	var one, all, room report
	get("/Library/Health?Kind=MissingArtwork&Room=main", &one)
	if len(one.Issues) != 1 || len(one.Issues[0].Samples) != 3 || *one.Issues[0].Here != 3 {
		t.Errorf("one kind: %+v", one)
	}
	if get("/Library/Health", &all); len(all.Issues) < 15 || all.Issues[0].Here != nil {
		t.Errorf("an app from before asks for no room and gets both: %d kinds", len(all.Issues))
	}
	key := one.Issues[0].Samples[0].ID
	if code := post(mux, "/Library/Health/Dismiss", `{"Kind":"MissingArtwork","Keys":["`+key+`"]}`).Code; code != 204 {
		t.Errorf("ignoring answered %d", code)
	}
	var left struct{ Ignored []store.Ignored }
	if get("/Library/Health/Ignored?Room=main", &left); len(left.Ignored) != 1 || left.Ignored[0].Key != key {
		t.Errorf("ignored: %+v", left)
	}
	if get("/Library/Health?Kind=MissingArtwork&Room=private", &room); *room.Issues[0].Here != 0 || len(room.Issues[0].Samples) != 0 {
		t.Errorf("the private room of a library with none: %+v", room)
	}
	// A body that says half of what to bring back brings nothing back, least of all everything.
	if code := post(mux, "/Library/Health/Restore", `{"Kind":"MissingArtwork"}`).Code; code != 400 {
		t.Errorf("half a request answered %d", code)
	}
	if code := post(mux, "/Library/Health/Restore", ``).Code; code != 200 {
		t.Errorf("no body answered %d", code)
	}
	if get("/Library/Health/Ignored", &left); len(left.Ignored) != 0 {
		t.Errorf("still ignored: %+v", left)
	}
}
