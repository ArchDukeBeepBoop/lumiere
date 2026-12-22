package api

import (
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/store"
	"lumiere-server/internal/wikidata"
)

func TestWomenAuthorsAreAuthorsAniListRecordsAsWomen(t *testing.T) {
	credits := []anilist.Credit{
		{Staff: 1, Name: "Rumiko Takahashi", Gender: "Female", Role: "Original Creator"},
		{Staff: 2, Name: "An Illustrator", Gender: "Female", Role: "Original Character Design"},
		{Staff: 3, Name: "A Director", Gender: "Female", Role: "Director"},
		{Staff: 4, Name: "No Gender Recorded", Role: "Original Creator"},
		{Staff: 5, Name: "A Novelist", Gender: "Female", Role: "Original Story (eps 1-3)"},
		{Staff: 1, Name: "Rumiko Takahashi", Gender: "Female", Role: "Original Story"},
		{Staff: 6, Name: "A Man", Gender: "Male", Role: "Original Creator"},
	}
	got := anilist.WomenAuthors(credits, nil)
	if len(got) != 2 || got[0] != "A Novelist" || got[1] != "Rumiko Takahashi" {
		t.Fatalf("%v", got)
	}
}

func TestWomenShelvesOneRowPerWomanMostTitlesFirst(t *testing.T) {
	w := func(name string) []anilist.Credit {
		return []anilist.Credit{{Name: name, Gender: "Female", Role: "Original Creator"}}
	}
	credits := map[int][]anilist.Credit{1: w("B Author"), 2: w("B Author"), 3: w("A Author"),
		4: {{Name: "A Man", Gender: "Male", Role: "Original Creator"}},
		5: append(w("A Author"), w("C Author")...)}
	matched := map[int][]string{1: {"s1"}, 2: {"s2"}, 3: {"s3"}, 4: {"s4"}, 5: {"s5"}, 6: {"s6"}}
	got := WomenShelves(credits, matched, nil)
	if len(got) != 3 || got[0].Name != "B Author" || len(got[0].Ids) != 2 ||
		got[1].Name != "A Author" || got[2].Name != "A Author & C Author" {
		t.Fatalf("%+v", got)
	}
}

// regression: no collection gathered the anime women wrote, nor rows by author (2026-12-16).
func TestWomenCreatorsCollectionRoomByRoomKeptInStepAndOff(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	for _, l := range [][2]string{{"vMain", "fMain"}, {"vPriv", "fPriv"}} {
		s.DB.Exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?)`, l[0], l[1])
	}
	s.SetMeta(metaPrivateLibraries, "vPriv")
	title := func(id, typ, lib, anilistID string) {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, ?, ?, 0, ?)`, id, typ, id, lib)
		s.SetItemValue(id, "provider:AniList", anilistID)
	}
	title("inuyasha", "Series", "fMain", "10")
	title("ranma", "Series", "fMain", "11")
	title("fma", "Series", "fMain", "20")
	title("season", "Season", "fMain", "20") // a season is never a member
	title("byaman", "Movie", "fMain", "30")
	title("private", "Series", "fPriv", "10")

	staff := map[int][]map[string]any{
		10: {{"role": "Original Creator", "node": map[string]any{"id": 1, "gender": "Female", "name": map[string]any{"full": "Rumiko Takahashi"}}}},
		11: {{"role": "Original Creator", "node": map[string]any{"id": 1, "gender": "Female", "name": map[string]any{"full": "Rumiko Takahashi"}}}},
		20: {{"role": "Original Creator", "node": map[string]any{"id": 2, "gender": "Female", "name": map[string]any{"full": "Hiromu Arakawa"}}}},
		30: {{"role": "Original Creator", "node": map[string]any{"id": 3, "gender": "Male", "name": map[string]any{"full": "A Man"}}}},
	}
	asked := 0
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		asked++
		var body struct{ Variables struct{ Ids []int } }
		json.NewDecoder(r.Body).Decode(&body)
		var media []map[string]any
		for _, id := range body.Variables.Ids {
			media = append(media, map[string]any{"id": id, "staff": map[string]any{"edges": staff[id]}})
		}
		json.NewEncoder(w).Encode(map[string]any{"data": map[string]any{"Page": map[string]any{"media": media}}})
	}))
	defer srv.Close()
	client := anilist.NewClient()
	client.Endpoint, client.Pace = srv.URL, time.Millisecond
	h := CollectionSuggestHandler{Store: s, DataDir: t.TempDir(), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}

	made, _ := h.womenCreators(context.Background(), client, noWikidata(t))
	main := s.CollectionWithValue(womenMarker, "library")
	room := s.CollectionWithValue(womenMarker, "room")
	if made != 2 || main == "" || room == "" || main == room {
		t.Fatalf("made %d, main %q, room %q", made, main, room)
	}
	shelves := s.Shelves(main)
	if len(shelves) != 2 || shelves[0].Name != "Rumiko Takahashi" || len(shelves[0].Ids) != 2 ||
		shelves[1].Name != "Hiromu Arakawa" || shelves[1].Ids[0] != "fma" {
		t.Fatalf("main shelves %+v", shelves)
	}
	if rs := s.Shelves(room); len(rs) != 1 || len(rs[0].Ids) != 1 || rs[0].Ids[0] != "private" {
		t.Fatalf("the room's title stays in the room: %+v", rs)
	}
	var inMain int
	s.DB.QueryRow(`SELECT count(*) FROM link WHERE parent_id = ?`, main).Scan(&inMain)
	if inMain != 3 {
		t.Fatalf("members %d", inMain)
	}

	// Asked once: a second pass reads the cache.
	before := asked
	title("maison", "Series", "fMain", "11")
	h.womenCreators(context.Background(), client, noWikidata(t))
	if asked != before {
		t.Fatalf("credits asked again")
	}
	s.DB.QueryRow(`SELECT count(*) FROM link WHERE parent_id = ?`, main).Scan(&inMain)
	if inMain != 4 {
		t.Fatalf("a new title joins: %d", inMain)
	}

	// The shelves route answers what the app reads.
	rec := httptest.NewRecorder()
	req := httptest.NewRequest("GET", "/Lumiere/CollectionShelves/"+main, nil)
	req.SetPathValue("id", main)
	h.CollectionShelves(rec, req)
	var got struct{ Shelves []store.Shelf }
	json.NewDecoder(rec.Body).Decode(&got)
	if len(got.Shelves) != 2 || got.Shelves[0].Name != "Rumiko Takahashi" {
		t.Fatalf("route %s", rec.Body.String())
	}

	// Switched off: both gone.
	s.SetMeta(store.MetaWomenCreators, "off")
	h.womenCreators(context.Background(), client, noWikidata(t))
	if s.CollectionWithValue(womenMarker, "library") != "" || s.CollectionWithValue(womenMarker, "room") != "" {
		t.Fatal("still there when switched off")
	}
}

// No answer is not "no women": a failed read leaves the titles unasked.
func TestWomenCreatorsFailedReadAsksAgain(t *testing.T) {
	s, _ := store.Open(filepath.Join(t.TempDir(), "data"))
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('x', 'Series', 'x', 0, 'f')`)
	s.SetItemValue("x", "provider:AniList", "10")
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusInternalServerError)
	}))
	defer srv.Close()
	client := anilist.NewClient()
	client.Endpoint, client.Pace = srv.URL, time.Millisecond
	h := CollectionSuggestHandler{Store: s, DataDir: t.TempDir(), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	h.womenCreators(context.Background(), client, noWikidata(t))
	if _, asked := s.AniListCredits(10); asked {
		t.Fatal("a failed read was cached as no credits")
	}
}

// noWikidata answers every query with nobody.
func noWikidata(t *testing.T) *wikidata.Client {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Write([]byte(`{"results":{"bindings":[]}}`))
	}))
	t.Cleanup(srv.Close)
	c := wikidata.NewClient()
	c.Endpoint = srv.URL
	return c
}

// regression: CLAMP and the women AniList records no gender for were left out (2026-12-16).
func TestUngenderedWomenComeFromWikidataAndTheList(t *testing.T) {
	s, _ := store.Open(filepath.Join(t.TempDir(), "data"))
	title := func(id, anilistID string) {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Series', ?, 0, 'f')`, id, id)
		s.SetItemValue(id, "provider:AniList", anilistID)
	}
	title("xxxholic", "1")
	title("byher", "2")
	title("byhim", "3")
	title("unknown", "4")
	credit := func(staff int, name string) []anilist.Credit {
		return []anilist.Credit{{Staff: staff, Name: name, Role: "Original Creator"}}
	}
	s.SaveAniListCredits(1, credit(96877, "CLAMP"))
	s.SaveAniListCredits(2, credit(500, "Linked Woman"))
	s.SaveAniListCredits(3, credit(600, "Named Man"))
	s.SaveAniListCredits(4, credit(700, "Nobody Knows"))
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		q := r.URL.Query().Get("query")
		if strings.Contains(q, "P11227") {
			w.Write([]byte(`{"results":{"bindings":[{"a":{"value":"500"},"g":{"value":"x/Q6581072"}}]}}`))
			return
		}
		w.Write([]byte(`{"results":{"bindings":[{"name":{"value":"Named Man"},"p":{"value":"x/Q9"},"g":{"value":"x/Q6581097"}}]}}`))
	}))
	defer srv.Close()
	wd := wikidata.NewClient()
	wd.Endpoint = srv.URL
	h := CollectionSuggestHandler{Store: s, DataDir: t.TempDir(), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	h.womenCreators(context.Background(), anilist.NewClient(), wd)
	var names []string
	for _, sh := range s.Shelves(s.CollectionWithValue(womenMarker, "library")) {
		names = append(names, sh.Name)
	}
	if strings.Join(names, ",") != "CLAMP,Linked Woman" {
		t.Fatalf("rows %v", names)
	}
	if g, _ := s.WikidataGender(700); g != "absent" {
		t.Fatalf("asked and not found is remembered: %q", g)
	}

	// The list emptied by hand: CLAMP goes.
	s.SetWomenStaff(nil)
	h.womenCreators(context.Background(), anilist.NewClient(), wd)
	if rows := s.Shelves(s.CollectionWithValue(womenMarker, "library")); len(rows) != 1 {
		t.Fatalf("rows %+v", rows)
	}
}

// No answer from Wikidata is not "not a woman": nothing is remembered.
func TestWikidataFailureAsksAgain(t *testing.T) {
	s, _ := store.Open(filepath.Join(t.TempDir(), "data"))
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('x', 'Series', 'x', 0, 'f')`)
	s.SetItemValue("x", "provider:AniList", "1")
	s.SaveAniListCredits(1, []anilist.Credit{{Staff: 5, Name: "Someone", Role: "Original Story"}})
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusServiceUnavailable)
	}))
	defer srv.Close()
	wd := wikidata.NewClient()
	wd.Endpoint = srv.URL
	h := CollectionSuggestHandler{Store: s, DataDir: t.TempDir(), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	h.womenCreators(context.Background(), anilist.NewClient(), wd)
	if _, asked := s.WikidataGender(5); asked {
		t.Fatal("a failed query was remembered as an answer")
	}
}
