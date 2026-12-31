package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

const (
	openOne = "a1111111111111111111111111111111"
	openTwo = "a2222222222222222222222222222222"
	roomOne = "b1111111111111111111111111111111"
	roomTwo = "b2222222222222222222222222222222"
)

// twoRooms is a film library and a private one, two films in each.
func twoRooms(t *testing.T) (*store.Store, ContainerHandler, CollectionSuggestHandler) {
	s, suggest := twoRoomStore(t)
	t.Cleanup(func() { s.Close() })
	for id, folder := range map[string]string{openOne: "fMain", openTwo: "fMain", roomOne: "fPriv", roomTwo: "fPriv"} {
		if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id, community_rating) VALUES (?, 'Movie', ?, 0, ?, 9)`, id, "Film "+id[:2], folder); err != nil {
			t.Fatal(err)
		}
	}
	suggest.DataDir = t.TempDir()
	return s, ContainerHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil)), ImageDir: t.TempDir()}, suggest
}

func to(h http.HandlerFunc, method, query, body string, path ...string) *httptest.ResponseRecorder {
	r := httptest.NewRequest(method, "/x?"+query, strings.NewReader(body))
	for i := 0; i+1 < len(path); i += 2 {
		r.SetPathValue(path[i], path[i+1])
	}
	w := httptest.NewRecorder()
	h(w, r)
	return w
}

func idIn(t *testing.T, w *httptest.ResponseRecorder) string {
	t.Helper()
	_, rest, ok := strings.Cut(w.Body.String(), `"Id":"`)
	if w.Code != 200 || !ok {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	id, _, _ := strings.Cut(rest, `"`)
	return id
}

// regression: a collection made in the private room was filed with the main room's, its name
// and a poster made of private titles with it; and a private title could be put in one there.
func TestRegressionACollectionIsKeptInTheRoomItsTitlesAreFrom(t *testing.T) {
	s, h, _ := twoRooms(t)
	rooms := roomsOf(t, s)
	private := func(id string) bool { return rooms.In(s.ItemLibrary(id), true) }
	for _, kind := range []string{"BoxSet", "Playlist"} {
		create := func(query string) string {
			t.Helper()
			return idIn(t, to(h.Create(kind), "POST", "Name=n&"+query, ""))
		}
		main := create("Ids=" + openOne)
		mixed := create("Ids=" + openOne + "," + roomOne)
		empty := create("Room=private")
		if private(main) || !private(mixed) || !private(empty) || private(create("")) {
			t.Errorf("%s: one of the main room's %v, one with a private title %v, one made in the room %v", kind, private(main), private(mixed), private(empty))
		}
		add := func(id, title string) int {
			return to(h.Add, "POST", "Ids="+title, "", "id", id).Code
		}
		if code := add(main, roomOne); code != http.StatusConflict {
			t.Errorf("%s: a private title went in one of the main room: %d", kind, code)
		}
		if held := members(s, main); held != openOne {
			t.Errorf("%s: it holds %s", kind, held)
		}
		if a, b, c := add(main, openTwo), add(empty, roomTwo), add(empty, openTwo); a != 204 || b != 204 || c != 204 {
			t.Errorf("%s: refused what belongs: %d %d %d", kind, a, b, c)
		}
		if w := to(h.Merge, "POST", "", "", "id", empty, "target", main); w.Code != http.StatusConflict {
			t.Errorf("%s: a private one was merged into one of the main room: %d %s", kind, w.Code, w.Body)
		}
		if gone := create("Ids=" + openOne + ",c3333333333333333333333333333333"); members(s, gone) != openOne {
			t.Errorf("%s: it lists a title that is not there: %s", kind, members(s, gone))
		}
	}
}

// regression: a smart collection with "any of these" reached every private title, and one
// whose library was made private went on showing its titles outside.
func TestRegressionASmartCollectionOfTheMainRoomHoldsNothingPrivate(t *testing.T) {
	s, _, h := twoRooms(t)
	rules := `{"Name":"Best","Rules":{"Match":"any","Rules":[{"Field":"library","Op":"is","Value":"vMain"},{"Field":"rating","Op":"≥","Value":"8"}]}}`
	best := idIn(t, to(h.SmartSave, "POST", "", rules))
	if held := members(s, best); held != openOne+openTwo && held != openTwo+openOne {
		t.Errorf("it holds %s", held)
	}
	s.SetMeta(store.MetaPrivateLibraries, "vPriv,vMain")
	h.FreshenSmart()
	if held := members(s, best); held != "" {
		t.Errorf("its library is private now, and it still holds %s", held)
	}
	// An id that is no collection was taken for one, and given its rules.
	if w := to(h.SmartSave, "POST", "", strings.Replace(rules, "{", `{"Id":"`+openOne+`",`, 1)); w.Code != http.StatusNotFound {
		t.Errorf("a film was saved as a smart collection: %d %s", w.Code, w.Body)
	}
}

// regression: an empty list was sent as null, which the apps cannot read.
func TestRegressionAnEmptyListIsNeverNull(t *testing.T) {
	s, _, h := twoRooms(t)
	for _, id := range []string{openOne, openTwo} {
		s.SetItemValue(id, "provider:TmdbCollection", "9")
	}
	made, err := s.CreateCollectionIn("Both", "", []string{openOne, openTwo})
	if err != nil {
		t.Fatal(err)
	}
	s.SetItemValue(made, "tmdb_collection", "9")
	for name, route := range map[string]http.HandlerFunc{"suggestions": h.Suggestions, "smart": h.SmartList, "ideas": h.SmartIdeas, "choices": h.SmartChoices, "themes": h.Themes} {
		if w := to(route, "GET", "", ""); w.Code != 200 || strings.Contains(w.Body.String(), "null") {
			t.Errorf("%s: %d %s", name, w.Code, w.Body)
		}
	}
}

// regression: whatever was in the address became part of a request to the movie database.
func TestRegressionAFilmSeriesIsANumber(t *testing.T) {
	s, h, suggest := twoRooms(t)
	id := idIn(t, to(h.Create("BoxSet"), "POST", "Name=n&Ids="+openOne, ""))
	for _, series := range []string{"9/../../movie/7", "9?language=fr", "-9", "0", "", url.PathEscape("9 ")} {
		if w := to(suggest.SetSeries, "POST", "", "", "id", id, "tmdb", series); w.Code != http.StatusBadRequest {
			t.Errorf("%q: %d %s", series, w.Code, w.Body)
		}
	}
	if got := valueOf(t, s, id, "tmdb_collection"); got != "" {
		t.Errorf("kept %q", got)
	}
}
