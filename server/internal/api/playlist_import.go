package api

import (
	"encoding/json"
	"io"
	"net/http"
	"strings"

	"lumiere-server/internal/jellyfin"
)

// A VLC playlist (.xspf, .m3u, .pls), imported as a saved playlist. The app
// reads the file and sends each entry's possible paths — the same file can
// arrive composed or decomposed — and the server matches them to the titles
// it holds, since the server and the files are on the same Mac.
//
// Each room keeps its own: imported outside the room the playlist takes only
// the regular libraries' titles, inside it only the room's, and a room
// playlist is filed in a private library so it is never listed outside. What
// was left out is counted, never named.
type playlistImport struct {
	Name    string     `json:"Name"`
	Entries [][]string `json:"Entries"`
}

// ImportPlaylist is POST /Lumiere/Playlists/Import[?Room=private].
func (h CollectionSuggestHandler) ImportPlaylist(w http.ResponseWriter, r *http.Request) {
	var body playlistImport
	if err := json.NewDecoder(io.LimitReader(r.Body, 8<<20)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	body.Name = strings.TrimSpace(body.Name)
	if body.Name == "" {
		body.Name = "Imported Playlist"
	}
	inRoom := r.URL.Query().Get("Room") == "private"
	private := map[string]bool{}
	for _, f := range h.privateFolders() {
		private[f] = true
	}
	var members []string
	seen := map[string]bool{}
	notInLibrary, otherRoom := 0, 0
	roomFolder := ""
	for _, candidates := range body.Entries {
		id, library := h.itemAtPath(candidates)
		switch {
		case id == "":
			notInLibrary++
		case private[library] != inRoom:
			otherRoom++
		case !seen[id]:
			seen[id] = true
			members = append(members, id)
			if roomFolder == "" && inRoom {
				roomFolder = library
			}
		}
	}
	result := map[string]any{"Added": len(members), "NotInLibrary": notInLibrary, "OtherRoom": otherRoom}
	if len(members) == 0 {
		// Nothing to save is said, not saved as an empty playlist.
		writeJSON(w, http.StatusUnprocessableEntity, result)
		return
	}
	id, err := h.Store.CreateContainer("Playlist", body.Name, members)
	if err == nil && inRoom {
		_, err = h.Store.DB.Exec(`UPDATE item SET parent_id = ?, library_id = ? WHERE id = ?`, roomFolder, roomFolder, id)
		h.Store.SetItemValue(id, "room:private", "1")
	}
	if err != nil {
		h.Log.Error("playlist import failed", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not save the playlist"})
		return
	}
	h.Log.Info("playlist imported", "added", len(members), "not in library", notInLibrary, "other room", otherRoom, "room", inRoom)
	result["Id"] = id
	writeJSON(w, http.StatusOK, result)
}

// itemAtPath is the playable title whose file is at one of these paths, and
// the library it is filed in; "" when none is.
func (h CollectionSuggestHandler) itemAtPath(candidates []string) (id, library string) {
	for _, path := range candidates {
		if path == "" {
			continue
		}
		err := h.Store.DB.QueryRow(`SELECT id, COALESCE(library_id, '') FROM item
			WHERE path = ? AND type IN ('Movie', 'Episode', 'Video', 'Audio') AND extra_type IS NULL
			LIMIT 1`, path).Scan(&id, &library)
		if err == nil {
			return id, library
		}
	}
	return "", ""
}

// RoomPlaylists is GET /Lumiere/Playlists?Room=private: the room's own
// playlists, which live in its libraries rather than in Playlists.
func (h CollectionSuggestHandler) RoomPlaylists(w http.ResponseWriter, r *http.Request) {
	items := []jellyfin.BaseItem{}
	if r.URL.Query().Get("Room") != "private" {
		writeJSON(w, http.StatusOK, jellyfin.ItemsResponse{Items: items})
		return
	}
	rows, err := h.Store.DB.Query(`SELECT i.id, i.name, (SELECT count(*) FROM link l WHERE l.parent_id = i.id)
		FROM item i JOIN item_value v ON v.item_id = i.id AND v.kind = 'room:private' AND v.value = '1'
		WHERE i.type = 'Playlist' ORDER BY i.sort_name COLLATE NOCASE`)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"query failed"})
		return
	}
	defer rows.Close()
	for rows.Next() {
		var it jellyfin.BaseItem
		var count int
		if rows.Scan(&it.Id, &it.Name, &count) == nil {
			it.Type, it.IsFolder, it.ChildCount = "Playlist", true, &count
			items = append(items, it)
		}
	}
	writeJSON(w, http.StatusOK, jellyfin.ItemsResponse{Items: items, TotalRecordCount: len(items)})
}
