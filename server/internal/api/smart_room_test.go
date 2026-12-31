package api

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

const (
	roomView   = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
	roomFolder = "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
	openView   = "cccccccccccccccccccccccccccccccc"
	openFolder = "dddddddddddddddddddddddddddddddd"
)

func smartRoomFixture(t *testing.T) (CollectionSuggestHandler, *store.Store) {
	t.Helper()
	dir := t.TempDir()
	s, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	exec := func(q string, args ...any) {
		if _, err := s.DB.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO item (id, type, name, is_folder) VALUES (?, 'CollectionFolder', 'Room', 1), (?, 'CollectionFolder', 'Films', 1)`, roomView, openView)
	exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?), (?, ?)`, roomView, roomFolder, openView, openFolder)
	for i := 0; i < 7; i++ {
		id := strings.Repeat(string(rune('a'+i)), 31) + "1"
		exec(`INSERT INTO item (id, type, name, is_folder, library_id, runtime_ticks) VALUES (?, 'Video', ?, 0, ?, ?)`,
			id, "v", roomFolder, int64(12*60*10_000_000))
		exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'studio', 'Quiet Studio')`, id)
		open := strings.Repeat(string(rune('a'+i)), 31) + "2"
		exec(`INSERT INTO item (id, type, name, is_folder, library_id, runtime_ticks) VALUES (?, 'Movie', ?, 0, ?, ?)`,
			open, "m", openFolder, int64(12*60*10_000_000))
		exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'studio', 'Loud Studio')`, open)
	}
	s.SetMeta(store.MetaPrivateLibraries, roomView)
	return CollectionSuggestHandler{Store: s, DataDir: dir, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}, s
}

// regression: the private room had no collection ideas at all — every idea
// left private libraries out, and smart collections ignored videos, which is
// most of the room.
func TestRegressionTheRoomGetsItsOwnCollectionIdeas(t *testing.T) {
	h, _ := smartRoomFixture(t)
	w := httptest.NewRecorder()
	h.SmartIdeas(w, httptest.NewRequest("GET", "/Lumiere/SmartCollections/Ideas?Room=private", nil))
	var got struct{ Items []smartIdea }
	json.NewDecoder(w.Body).Decode(&got)
	names := map[string]int{}
	for _, idea := range got.Items {
		names[idea.Name] = idea.Count
		named := false
		for _, r := range idea.Rules.Rules {
			named = named || (r.Field == "library" && r.Value == roomView)
		}
		if !named {
			t.Errorf("%q does not name the room's library, so it would be made outside the room", idea.Name)
		}
	}
	if names["Quiet Studio"] != 7 || names["Under 20 Minutes · Room"] != 7 {
		t.Fatalf("room ideas: %v", names)
	}
	if _, leaked := names["Loud Studio"]; leaked {
		t.Fatalf("an idea from outside the room was offered inside it: %v", names)
	}
	// And outside the room nothing of the room's is offered.
	w = httptest.NewRecorder()
	h.SmartIdeas(w, httptest.NewRequest("GET", "/Lumiere/SmartCollections/Ideas", nil))
	if strings.Contains(w.Body.String(), "Quiet Studio") {
		t.Fatal("the room's studio was offered outside the room")
	}
}

// regression: made in the room, kept in the room — and listed only there.
func TestRegressionRoomCollectionsStayInTheRoom(t *testing.T) {
	h, s := smartRoomFixture(t)
	save := func(query, body string) *httptest.ResponseRecorder {
		w := httptest.NewRecorder()
		h.SmartSave(w, httptest.NewRequest("POST", "/Lumiere/SmartCollections"+query, strings.NewReader(body)))
		return w
	}
	if w := save("?Room=private", `{"Name":"Loose","Rules":{"Rules":[{"Field":"runtime","Op":"≤","Value":"20"}]}}`); w.Code != 400 {
		t.Fatalf("a room collection naming no room library was saved: %d", w.Code)
	}
	w := save("?Room=private", `{"Name":"Short","Rules":{"Rules":[{"Field":"library","Op":"is","Value":"`+roomView+`"},{"Field":"runtime","Op":"≤","Value":"20"}]}}`)
	var made struct {
		Id    string
		Count int
	}
	json.NewDecoder(w.Body).Decode(&made)
	if made.Count != 7 {
		t.Fatalf("the room's videos were left out: %d (%s)", made.Count, w.Body.String())
	}
	var library string
	s.DB.QueryRow(`SELECT library_id FROM item WHERE id = ?`, made.Id).Scan(&library)
	if library != roomFolder {
		t.Fatalf("made in %q, not the room's library", library)
	}
	list := func(query string) string {
		w := httptest.NewRecorder()
		h.SmartList(w, httptest.NewRequest("GET", "/Lumiere/SmartCollections"+query, nil))
		return w.Body.String()
	}
	if !strings.Contains(list("?Room=private"), "Short") || strings.Contains(list(""), "Short") {
		t.Fatal("a room collection must be listed in the room and nowhere else")
	}
}
