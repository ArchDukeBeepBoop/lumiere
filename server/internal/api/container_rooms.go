package api

import (
	"net/http"
)

// A collection or a playlist belongs to one room, and is listed in that one only.

// homeFor is where one made of these titles is kept: "" with the main room's, otherwise the
// private library it goes in. One private title is enough, and so is being made from the
// private room: listed outside, its name and its poster would be too. The members come back
// without those that are gone.
func (h ContainerHandler) homeFor(members []string, fromRoom bool) (library string, held []string, err error) {
	rooms, err := h.Store.LibraryRooms()
	if err != nil {
		return "", nil, err
	}
	in, err := h.Store.LibrariesOf(members)
	if err != nil {
		return "", nil, err
	}
	for _, m := range members {
		folder, there := in[m]
		if !there {
			continue
		}
		held = append(held, m)
		if private, known := rooms.Room(folder); private && known && library == "" {
			library = folder
		} else if private {
			fromRoom = true
		}
	}
	if folders := rooms.PrivateFolders(); library == "" && fromRoom && len(folders) > 0 {
		library = folders[0]
	}
	return library, held, nil
}

// refusesPrivate answers a request to put a private title in a collection or playlist of the
// main room, and says whether it was one.
func (h ContainerHandler) refusesPrivate(w http.ResponseWriter, id string, members []string) bool {
	rooms, err := h.Store.LibraryRooms()
	if unread(w, h.Log, err) {
		return true
	}
	in, err := h.Store.LibrariesOf(append([]string{id}, members...))
	if unread(w, h.Log, err) {
		return true
	}
	if rooms.In(in[id], true) {
		return false
	}
	for _, m := range members {
		if rooms.In(in[m], true) {
			writeJSON(w, http.StatusConflict, errorBody{"a title of the private room can only go in a collection or playlist made there"})
			return true
		}
	}
	return false
}
