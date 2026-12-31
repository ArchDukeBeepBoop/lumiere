package api

import (
	"bytes"
	"context"
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"regexp"
	"strings"
	"testing"
	"time"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

func ask(t *testing.T, h http.HandlerFunc, method, path, body string) *httptest.ResponseRecorder {
	t.Helper()
	w := httptest.NewRecorder()
	h(w, httptest.NewRequest(method, path, strings.NewReader(body)))
	return w
}

// regression: GET /Lumiere/Private answered an empty list when it could not be read, and
// every phone and TV took it as "nothing is private" and showed the room.
func TestRegressionAnUnreadablePrivateListIsAnError(t *testing.T) {
	h, s := smartRoomFixture(t)
	p := PrivateHandler{Store: s}
	if w := ask(t, p.PrivateLibraries, "GET", "/Lumiere/Private", ""); w.Code != 200 || !strings.Contains(w.Body.String(), roomView) {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if _, err := s.DB.Exec(`ALTER TABLE meta RENAME TO meta_away`); err != nil {
		t.Fatal(err)
	}
	mux, authed := http.NewServeMux(), http.NewServeMux()
	WidgetHandler{Store: s, Images: func(http.ResponseWriter, *http.Request) {}}.Register(mux, authed)
	widget := func(w http.ResponseWriter, r *http.Request) { r.RemoteAddr = "127.0.0.1:5000"; mux.ServeHTTP(w, r) }
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	for path, f := range map[string]http.HandlerFunc{
		"/Lumiere/Private":                  p.PrivateLibraries,
		"/Lumiere/Widget":                   widget,
		"/Lumiere/SmartCollections/Choices": h.SmartChoices,
		"/Lumiere/SmartCollections/Ideas":   h.SmartIdeas,
		"/Lumiere/Collections/Suggestions":  h.Suggestions,
		"/Lumiere/Collections/Themes":       h.Themes,
		"/Lumiere/Collections/AniList":      h.AniListStatus,
		"/Lumiere/Stats":                    h.Stats,
		"/Lumiere/Pack":                     PackHandler{Store: s, Log: quiet}.Pack,
		"/Lumiere/Overview":                 ItemsHandler{Store: s, Log: quiet}.Overview,
		"/Items/Removed":                    RemovalHandler{Store: s, Log: quiet}.Removed,
	} {
		if w := ask(t, f, "GET", path, ""); w.Code != http.StatusInternalServerError {
			t.Errorf("%s answered %d without knowing what is private: %.120s", path, w.Code, w.Body)
		}
	}
}

// regression: the smart collection editor offered every genre, tag, studio and library,
// those only the private libraries have included, whichever room it was opened in.
func TestRegressionSmartChoicesAreOneRooms(t *testing.T) {
	h, s := smartRoomFixture(t)
	s.DB.Exec(`UPDATE item SET type = 'Movie' WHERE type = 'Video'`)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) SELECT id, 'tag', 'quiet tag' FROM item WHERE library_id = ?`, roomFolder)
	s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) SELECT id, 'tag', 'loud tag' FROM item WHERE library_id = ?`, openFolder)
	main := ask(t, h.SmartChoices, "GET", "/Lumiere/SmartCollections/Choices", "").Body.String()
	for _, private := range []string{"Quiet Studio", "quiet tag", roomView} {
		if strings.Contains(main, private) {
			t.Errorf("%q was offered outside the room", private)
		}
	}
	if !strings.Contains(main, "Loud Studio") || !strings.Contains(main, openView) {
		t.Errorf("the main room's own are missing: %s", main)
	}
	room := ask(t, h.SmartChoices, "GET", "/Lumiere/SmartCollections/Choices?Room=private", "").Body.String()
	if !strings.Contains(room, "Quiet Studio") || !strings.Contains(room, "quiet tag") || strings.Contains(room, "Loud Studio") {
		t.Errorf("the room's choices: %s", room)
	}
}

// regression: Library Health's removed list named private titles outside the room.
func TestRegressionRemovedTitlesAreListedInTheirOwnRoom(t *testing.T) {
	_, s := smartRoomFixture(t)
	for id, folder := range map[string]string{"r1": roomFolder, "o1": openFolder, "o2": openFolder} {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Movie', ?, 0, ?)`, id, "Title "+id, folder)
		if _, err := s.Remove(id); err != nil {
			t.Fatal(err)
		}
	}
	h := RemovalHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	type answer struct {
		Items     []store.RemovedItem
		Elsewhere int
	}
	for path, want := range map[string][2]int{"/Items/Removed": {2, 1}, "/Items/Removed?Room=private": {1, 2}} {
		var got answer
		json.NewDecoder(ask(t, h.Removed, "GET", path, "").Body).Decode(&got)
		if len(got.Items) != want[0] || got.Elsewhere != want[1] {
			t.Errorf("%s listed %d with %d elsewhere, want %v", path, len(got.Items), got.Elsewhere, want)
		}
		for _, it := range got.Items {
			if (it.ID == "r1") != strings.Contains(path, "private") {
				t.Errorf("%s listed %s", path, it.ID)
			}
		}
	}
}

// regression: Settings showed the title a naming pass was on, private ones included.
func TestRegressionTheNamingPassDoesNotNameAPrivateTitle(t *testing.T) {
	_, s := smartRoomFixture(t)
	h := &MetadataHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	private, open := strings.Repeat("a", 31)+"1", strings.Repeat("a", 31)+"2"
	h.showing(private, "Quiet Title")
	if h.progress.Current != "A private title" {
		t.Errorf("shown as %q", h.progress.Current)
	}
	h.showing(open, "Loud Title")
	if h.progress.Current != "Loud Title" {
		t.Errorf("an ordinary title is shown as %q", h.progress.Current)
	}
}

// regression: a film series was filled with a show that has the same number at the movie
// database, and with films from the other room (2026-12-27: a private show in an ordinary
// collection, in its count and its picture).
func TestRegressionAFilmSeriesHoldsOnlyItsOwnFilms(t *testing.T) {
	h, s := smartRoomFixture(t)
	add := func(id, typ, folder, tmdb string) {
		s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, ?, ?, 0, ?)`, id, typ, id, folder)
		s.SetItemValue(id, "provider:Tmdb", tmdb)
	}
	add("film1", "Movie", openFolder, "11")
	add("film2", "Movie", openFolder, "12")
	add("same", "Series", openFolder, "12")
	add("byhand", "Series", openFolder, "999")
	add("roomfilm", "Movie", roomFolder, "13")
	id, err := s.CreateCollectionIn("A Series", "", []string{"film1", "same", "byhand"})
	if err != nil {
		t.Fatal(err)
	}
	s.SetItemValue(id, "tmdb_collection", "500")
	series, _ := json.Marshal(metadata.TMDBCollection{ID: "500", Name: "A Series",
		Parts: []metadata.TMDBPart{{ID: "11"}, {ID: "12"}, {ID: "13"}}})
	s.SetMeta("tmdbcoll:500", string(series))
	h.FillFromSeries(context.Background(), false)
	got := members(s, id)
	if strings.Contains(got, "same") || strings.Contains(got, "roomfilm") {
		t.Errorf("the series holds what is not its own: %s", got)
	}
	for _, want := range []string{"film1", "film2", "byhand"} {
		if !strings.Contains(got, want) {
			t.Errorf("%s is missing: %s", want, got)
		}
	}
}

// The log goes by ids: whether a title is private is not known where a line is written, and
// logsafe can only hide folders and the libraries' own names.
func TestNoLogLineCarriesATitle(t *testing.T) {
	if _, bad := titlesLogged(`h.Log.Info("refresh: lookup failed", "item", item.Name, "error", err)`); len(bad) != 1 {
		t.Fatal("the check does not see a title in a log line")
	}
	seen := 0
	for _, dir := range []string{"..", "../../cmd"} {
		filepath.WalkDir(dir, func(path string, d os.DirEntry, err error) error {
			if err != nil || d.IsDir() || !strings.HasSuffix(path, ".go") || strings.HasSuffix(path, "_test.go") {
				return err
			}
			data, err := os.ReadFile(path)
			if err != nil {
				return err
			}
			calls, bad := titlesLogged(string(data))
			seen += calls
			for _, name := range bad {
				t.Errorf("%s logs a name (%s): use its id", path, name)
			}
			return nil
		})
	}
	if seen < 100 {
		t.Fatalf("only %d log calls found; the check reads nothing", seen)
	}
}

var (
	logCall   = regexp.MustCompile(`(?:[Ll]og|slog)\.(?:Info|Warn|Error|Debug)\(`)
	titleUsed = regexp.MustCompile(`\b(\w+(?:\.\w+)*)\.(?:Name|name|SeriesName|Title|title|OriginalTitle)\b`)
	// A library's folder is not a title, and logsafe knows the private ones' names.
	namesAllowed = map[string]bool{"root": true, "identity": true, "places": true, "l": true}
)

// titlesLogged counts the log calls in a source file, and lists the names they write.
func titlesLogged(source string) (calls int, names []string) {
	for _, at := range logCall.FindAllStringIndex(source, -1) {
		calls++
		for _, m := range titleUsed.FindAllStringSubmatch(argumentsAt(source, at[1]), -1) {
			if !namesAllowed[m[1]] {
				names = append(names, m[0])
			}
		}
	}
	return calls, names
}

// argumentsAt is a call's arguments, from just after its bracket.
func argumentsAt(source string, from int) string {
	depth := 1
	for i := from; i < len(source); i++ {
		switch source[i] {
		case '(':
			depth++
		case ')':
			if depth--; depth == 0 {
				return source[from:i]
			}
		}
	}
	return source[from:]
}

// The Mac sends its list at every start: only another list sets the collections right again.
func TestTheRoomsAreSetRightWhenTheListOfPrivateLibrariesChanges(t *testing.T) {
	s, containers, suggest := twoRooms(t)
	changed := make(chan bool, 9)
	h := PrivateHandler{Store: s, Changed: func() { suggest.RoomsChanged(); changed <- true }}
	s.SetMeta(store.MetaPrivateLibraries, "")
	id := idIn(t, to(containers.Create("BoxSet"), "POST", "Name=n&Ids="+roomOne, ""))
	send := func(body string) bool {
		t.Helper()
		if w := to(h.SetPrivateLibraries, "POST", "", body); w.Code != http.StatusNoContent {
			t.Fatalf("%d %s", w.Code, w.Body)
		}
		select {
		case <-changed:
			return true
		case <-time.After(300 * time.Millisecond):
			return false
		}
	}
	if s.IsPrivate(id) {
		t.Fatal("private before anything is")
	}
	if !send(`{"Libraries":["vPriv"]}`) || !s.IsPrivate(id) {
		t.Error("the library is private, and the collection of its titles is still outside")
	}
	if send(`{"Libraries":["vPriv"]}`) {
		t.Error("the same list again set off the work again")
	}
	if to(h.SkipLookups, "POST", "", `{"Libraries":["vPriv"]}`); len(changed) != 0 {
		t.Error("another list set it off")
	}
}

// regression: a query that failed was written to the log whole, search words and all.
func TestRegressionTheLogDoesNotHoldWhatWasSearchedFor(t *testing.T) {
	s, _, _ := twoRooms(t)
	s.Close()
	var log bytes.Buffer
	items := ItemsHandler{Store: s, Log: slog.New(slog.NewTextHandler(&log, nil))}
	for _, h := range []http.HandlerFunc{items.Items, items.Artists} {
		to(h, "GET", "SearchTerm=something+private&Limit=5", "")
	}
	if text := log.String(); strings.Contains(text, "something") || strings.Count(text, "SearchTerm") != 2 {
		t.Errorf("the log says %s", text)
	}
}
