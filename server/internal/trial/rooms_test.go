package trial

import (
	"log/slog"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"

	"lumiere-server/internal/api"
	"lumiere-server/internal/leaks"
	"lumiere-server/internal/store"
)

// roomsStayApart asks for everything that is answered for one room, and looks for the private
// room's names in what the main room gets. Only a real library shows it: 797 people were offered
// by name outside the room (2026-12-28), and the test for it passed because its library and that
// library's folder had one id, which no real one has. Counts only: a name is never printed.
func roomsStayApart(t *testing.T, s *store.Store, dir string, log *slog.Logger) {
	rooms, err := s.LibraryRooms()
	if err != nil {
		t.Fatal(err)
	}
	names, err := leaks.Names(s)
	if err != nil {
		t.Fatal(err)
	}
	if !rooms.HasPrivate || names.Count == 0 {
		t.Log("nothing in this library is private; the rooms were not compared")
		return
	}
	items := api.ItemsHandler{Store: s, Log: log}
	suggest := api.CollectionSuggestHandler{Store: s, DataDir: dir, Log: log}
	health := api.HealthHandler{Store: s, Log: log}
	asked := map[string]http.HandlerFunc{
		"an overview":               items.Overview,
		"collection suggestions":    suggest.Suggestions,
		"the storage page":          suggest.Stats,
		"what was made smaller":     suggest.Smaller,
		"smart collections":         suggest.SmartList,
		"smart collection ideas":    suggest.SmartIdeas,
		"smart collection choices":  suggest.SmartChoices,
		"themed collections":        suggest.Themes,
		"playlists":                 suggest.RoomPlaylists,
		"the subtitle queue":        api.SubtitleHandler{Store: s, DataDir: dir, Log: log}.QueueStatus,
		"what was removed":          api.RemovalHandler{Store: s, Log: log}.Removed,
		"what to take on a trip":    api.PackHandler{Store: s, Log: log}.Pack,
		"library health":            health.Report,
		"what health ignores":       health.Ignored,
		"what the widget shows":     api.WidgetHandler{Store: s}.Feed,
		"people whose names say an": items.Persons,
		"people whose names say ar": items.Persons,
	}
	for _, kind := range []string{"MissingEpisodes", "DuplicateCollections", "UnnamedEpisodes", "MissingArtwork", "MisfiledEpisodes", "DuplicateEpisodes",
		"UnplacedExtras", "UnplacedFiles", "DuplicateCopies", "DuplicateFilms", "Incomplete", "Unreadable"} {
		asked["every one of "+kind] = func(w http.ResponseWriter, r *http.Request) {
			room := "main"
			if r.URL.Query().Get("Room") != "" {
				room = "private"
			}
			health.Report(w, httptest.NewRequest("GET", "/?Kind="+kind+"&Room="+room, nil))
		}
	}
	// Every library that is not private, asked for whole and by what it can be narrowed to (level 27).
	standings := &api.StandingsHandler{Store: s, Log: log}
	var slowest time.Duration
	everyLibrary := func(ask http.HandlerFunc) http.HandlerFunc {
		return func(w http.ResponseWriter, r *http.Request) {
			private := map[string]bool{}
			for _, view := range rooms.PrivateViews() {
				private[view] = true
			}
			inRoom, seen := r.URL.Query().Get("Room") != "", map[string]bool{}
			for _, view := range rooms.View {
				if private[view] != inRoom || seen[view] {
					continue
				}
				seen[view] = true
				one := httptest.NewRequest("GET", "/", nil)
				one.SetPathValue("id", view)
				began := time.Now()
				ask(w, one)
				// A page of a library is waited for by whoever opened it. The first call works the facts out.
				if took := time.Since(began); took > slowest && len(seen) > 1 {
					slowest = took
				}
			}
		}
	}
	asked["every library's titles"] = everyLibrary(standings.Titles)
	asked["what every library offers"] = everyLibrary(standings.Choices)
	private := url.QueryEscape(strings.Join(rooms.PrivateViews(), ","))
	inside := 0
	for what, ask := range asked {
		main, room := "/?", "/?Room=private"
		if what == "library health" {
			main = "/?Room=main"
		}
		if of, term, is := strings.Cut(what, " say "); is && of != "" {
			main = "/?Limit=1000000&searchTerm=" + term + "&ExcludeLibraryIds=" + private
			room = "/?Limit=1000000&searchTerm=" + term + "&LibraryIds=" + private
		}
		answer := func(address string) int {
			w := httptest.NewRecorder()
			ask(w, httptest.NewRequest("GET", address, nil))
			if w.Code != http.StatusOK {
				t.Errorf("%s answered %d", what, w.Code)
			}
			return names.In(w.Body.Bytes())
		}
		if n := answer(main); n > 0 {
			t.Errorf("%s: %d of the private room's names reach the main room", what, n)
		}
		inside += answer(room)
	}
	if slowest > 3*time.Second {
		t.Errorf("a library took %s to list", slowest)
	}
	t.Logf("the slowest library, whole: %s", slowest.Round(time.Millisecond))
	// The room's own answers hold them, or this could not have failed.
	if inside == 0 {
		t.Error("the private room's own answers name nothing: this check sees nothing")
	}
	t.Logf("the rooms stay apart: %d names looked for in %d answers, %d in the private room's own", names.Count, len(asked), inside)
}
