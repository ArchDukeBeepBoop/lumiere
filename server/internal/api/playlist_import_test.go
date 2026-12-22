package api

import (
	"encoding/json"
	"net/http/httptest"
	"strings"
	"testing"
)

// Feature guard: a VLC playlist becomes a saved playlist of the library's own
// titles, matched by path; each room keeps its own; a room playlist is filed
// in the room's library and listed only there; nothing matched saves nothing.
func TestPlaylistImportKeepsEachRoomsOwn(t *testing.T) {
	h, s := smartRoomFixture(t)
	exec := func(q string, args ...any) {
		if _, err := s.DB.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	room := strings.Repeat("a", 31) + "1"
	open := strings.Repeat("a", 31) + "2"
	exec(`UPDATE item SET path = '/m/room é.mkv' WHERE id = ?`, room)
	exec(`UPDATE item SET path = '/m/open.mkv' WHERE id = ?`, open)
	body := `{"Name":"Mine","Entries":[["/m/room é.mkv","/m/room é.mkv"],["/m/open.mkv"],["/m/missing.mkv"],["/m/open.mkv"]]}`
	post := func(query string) (int, map[string]any) {
		w := httptest.NewRecorder()
		h.ImportPlaylist(w, httptest.NewRequest("POST", "/Lumiere/Playlists/Import"+query, strings.NewReader(body)))
		var got map[string]any
		json.NewDecoder(w.Body).Decode(&got)
		return w.Code, got
	}
	code, outside := post("")
	if code != 200 || outside["Added"] != 1.0 || outside["OtherRoom"] != 1.0 || outside["NotInLibrary"] != 1.0 {
		t.Fatalf("outside the room: %d %v — want the regular title once, the room's left out", code, outside)
	}
	code, inside := post("?Room=private")
	if code != 200 || inside["Added"] != 1.0 || inside["OtherRoom"] != 2.0 {
		t.Fatalf("inside the room: %d %v — want the room's title (matched decomposed), the rest left out", code, inside)
	}
	var library string
	s.DB.QueryRow(`SELECT library_id FROM item WHERE id = ?`, inside["Id"]).Scan(&library)
	if library != roomFolder {
		t.Fatalf("a room playlist was filed in %q, not the room's library", library)
	}
	w := httptest.NewRecorder()
	h.RoomPlaylists(w, httptest.NewRequest("GET", "/Lumiere/Playlists?Room=private", nil))
	if !strings.Contains(w.Body.String(), `"Mine"`) || strings.Count(w.Body.String(), `"Playlist"`) != 1 {
		t.Fatalf("the room lists its own playlist only: %s", w.Body.String())
	}
	w = httptest.NewRecorder()
	h.RoomPlaylists(w, httptest.NewRequest("GET", "/Lumiere/Playlists", nil))
	if strings.Contains(w.Body.String(), "Mine") {
		t.Fatal("the room's playlists were listed outside it")
	}
	body = `{"Name":"Nothing","Entries":[["/m/missing.mkv"]]}`
	if code, _ := post(""); code != 422 {
		t.Fatalf("nothing matched must save nothing: %d", code)
	}
}
