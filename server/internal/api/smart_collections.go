package api

import (
	"encoding/json"
	"io"
	"lumiere-server/internal/background"
	"net/http"
	"sort"
	"strings"
	"time"

	"lumiere-server/internal/store"
)

// Smart collections over HTTP, and the refresher that keeps them current.
// See store/smart.go for what a rule can say.

type smartBody struct {
	Id    string           `json:"Id,omitempty"`
	Name  string           `json:"Name"`
	Rules store.SmartRules `json:"Rules"`
}

// membersOf is what the rules match for a collection of one room. The main room's never holds
// a private title, whatever its rules name: the library a rule names can be made private later.
func (h CollectionSuggestHandler) membersOf(rules store.SmartRules, private bool) ([]string, error) {
	if private {
		return h.Store.SmartMembers(rules, nil)
	}
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		return nil, err
	}
	return h.Store.SmartMembers(rules, &rooms)
}

// isRooms is whether a collection is kept in the private room.
func (h CollectionSuggestHandler) isRooms(id string) (bool, error) {
	v, err := h.Store.ItemValue(id, "room:private")
	return v == "1", err
}

// membersAsked are the titles a request's rules match, in the room the collection goes in; ok
// is false when the request was answered.
func (h CollectionSuggestHandler) membersAsked(w http.ResponseWriter, rules store.SmartRules) (members []string, library string, ok bool) {
	library, err := h.smartRoom(rules)
	if unread(w, h.Log, err) {
		return nil, "", false
	}
	if err := rules.Check(); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{err.Error()})
		return nil, "", false
	}
	members, err = h.membersOf(rules, library != "")
	return members, library, !unread(w, h.Log, err)
}

// SmartList is GET /Lumiere/SmartCollections.
func (h CollectionSuggestHandler) SmartList(w http.ResponseWriter, r *http.Request) {
	type entry struct {
		Id, Name string
		Rules    store.SmartRules
		Count    int
	}
	out := []entry{}
	// Each room lists its own: a private collection's name is not shown
	// outside the room, and the room does not list the rest.
	private := inRoom(r)
	all, err := h.Store.SmartCollections()
	if unread(w, h.Log, err) {
		return
	}
	for id, rules := range all {
		is, err := h.isRooms(id)
		if unread(w, h.Log, err) {
			return
		}
		if is != private {
			continue
		}
		var name string
		var count int
		if unread(w, h.Log, h.Store.DB.QueryRow(`SELECT name, (SELECT count(*) FROM link WHERE parent_id = item.id)
			FROM item WHERE id = ?`, id).Scan(&name, &count)) {
			return
		}
		out = append(out, entry{id, name, rules, count})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Name < out[j].Name })
	writeJSON(w, http.StatusOK, map[string]any{"Items": out})
}

// SmartPreview is POST /Lumiere/SmartCollections/Preview {"Rules": …}: how
// many titles the rules match now, and the first few, while they are edited.
func (h CollectionSuggestHandler) SmartPreview(w http.ResponseWriter, r *http.Request) {
	var body smartBody
	if err := json.NewDecoder(io.LimitReader(r.Body, 64<<10)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	members, _, ok := h.membersAsked(w, body.Rules)
	if !ok {
		return
	}
	names := []string{}
	for _, id := range members[:min(12, len(members))] {
		names = append(names, h.Store.ItemName(id))
	}
	writeJSON(w, http.StatusOK, map[string]any{"Count": len(members), "Names": names})
}

// SmartSave is POST /Lumiere/SmartCollections: create, or with an Id update,
// a smart collection; its members are filled at once.
func (h CollectionSuggestHandler) SmartSave(w http.ResponseWriter, r *http.Request) {
	var body smartBody
	if err := json.NewDecoder(io.LimitReader(r.Body, 64<<10)).Decode(&body); err != nil {
		writeJSON(w, http.StatusBadRequest, errorBody{"unreadable body"})
		return
	}
	body.Name = strings.TrimSpace(body.Name)
	if body.Name == "" {
		writeJSON(w, http.StatusBadRequest, errorBody{"a smart collection needs a name"})
		return
	}
	// Made in the room, kept in the room: without a rule naming one of its
	// libraries the collection would land in the Collections library, outside.
	members, room, ok := h.membersAsked(w, body.Rules)
	if !ok {
		return
	}
	if inRoom(r) && room == "" {
		writeJSON(w, http.StatusBadRequest, errorBody{"in the private room, add a rule naming one of its libraries"})
		return
	}
	raw, _ := json.Marshal(body.Rules)
	id := store.NormalizeID(body.Id)
	if id == "" {
		var err error
		id, err = h.Store.CreateCollectionIn(body.Name, room, members)
		if err != nil {
			writeJSON(w, http.StatusInternalServerError, errorBody{"could not create"})
			return
		}
	} else {
		held, err := h.Store.IsContainer(id)
		if unread(w, h.Log, err) {
			return
		}
		if !held {
			writeJSON(w, http.StatusNotFound, errorBody{"no such collection"})
			return
		}
		is, err := h.isRooms(id)
		if unread(w, h.Log, err) {
			return
		}
		if is != (room != "") {
			writeJSON(w, http.StatusConflict, errorBody{"these rules belong to the other room; make a new collection for them"})
			return
		}
		h.Store.DB.Exec(`UPDATE item SET name = ?, sort_name = ? WHERE id = ? AND type = 'BoxSet'`, body.Name, body.Name, id)
		if _, _, err := h.Store.SyncLinks(id, members); unread(w, h.Log, err) {
			return
		}
	}
	h.Store.OrderLinks(id, members)
	h.Store.SetItemValue(id, "smart:rules", string(raw))
	h.franchisePoster(id)
	writeJSON(w, http.StatusOK, map[string]any{"Id": id, "Count": len(members)})
}

// smartRoom is the private library a collection belongs in, when a rule
// names one; "" is the Collections library.
func (h CollectionSuggestHandler) smartRoom(rules store.SmartRules) (string, error) {
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		return "", err
	}
	for _, r := range rules.Rules {
		if r.Field != "library" || r.Op != "is" {
			continue
		}
		for _, folder := range rooms.PrivateFolders() {
			if rooms.View[folder] == strings.TrimSpace(r.Value) {
				return folder, nil
			}
		}
	}
	return "", nil
}

// KeepSmartFresh re-reads every smart collection's rules every ten minutes —
// cheap queries, so a title added, watched or rated shows up where it now
// belongs without anyone pressing anything.
func (h CollectionSuggestHandler) KeepSmartFresh() {
	background.Go("smart collections", func() {
		for {
			if !background.Sleep(10 * time.Minute) {
				return
			}
			h.FreshenSmart()
		}
	})
}

// FreshenSmart fills every smart collection with what its rules match now.
func (h CollectionSuggestHandler) FreshenSmart() {
	all, err := h.Store.SmartCollections()
	if err != nil {
		return
	}
	for id, rules := range all {
		private, err := h.isRooms(id)
		if err != nil {
			continue
		}
		members, err := h.membersOf(rules, private)
		if err != nil {
			continue
		}
		a, r, err := h.Store.SyncLinks(id, members)
		if err != nil {
			continue
		}
		h.Store.OrderLinks(id, members)
		if a+r > 0 {
			h.franchisePoster(id)
		}
	}
}
