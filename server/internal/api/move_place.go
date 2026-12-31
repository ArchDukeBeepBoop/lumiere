package api

import (
	"errors"
	"path/filepath"
	"strings"

	"lumiere-server/internal/store"
)

var errNoPlace = errors.New("no such folder")

// place is an item named by its id, or by its path. The folder view shows folders no row
// stands for (a film's own folder, a season's), and those have only a path.
func (h HealthHandler) place(ref string) (store.Item, error) {
	if !strings.HasPrefix(ref, "/") {
		item, err := h.Store.ItemByID(store.NormalizeID(ref))
		if err != nil && !notThere(err) {
			return store.Item{}, errUnread
		}
		return item, err
	}
	libraries, err := h.Store.ListLibraries()
	if err != nil {
		return store.Item{}, errUnread
	}
	path := filepath.Clean(ref)
	real, err := filepath.EvalSymlinks(path)
	if err != nil {
		return store.Item{}, errNoPlace
	}
	found := store.Item{Path: path, Name: filepath.Base(path)}
	longest := 0
	for _, library := range libraries {
		for _, root := range library.Folders {
			realRoot, err := filepath.EvalSymlinks(root.Path)
			if err != nil || !inside(path, root.Path) || !inside(real, realRoot) || len(root.Path) <= longest {
				continue
			}
			longest, found.LibraryID = len(root.Path), root.ID
		}
	}
	if longest == 0 {
		return store.Item{}, errNoPlace
	}
	return found, nil
}

// inside tells whether path is somewhere below root. The root itself is not.
func inside(path, root string) bool {
	return strings.HasPrefix(path, strings.TrimSuffix(filepath.Clean(root), "/")+"/")
}

// destination is the folder to move into. A library's own id is its top: of several folders,
// the one the first item is in.
func (h HealthHandler) destination(ref, first string) (store.Item, error) {
	dest, err := h.place(ref)
	if err != nil || dest.Type != "CollectionFolder" {
		return dest, err
	}
	item, err := h.place(first)
	if err != nil {
		return store.Item{}, err
	}
	folders, err := h.Store.LibraryFolders(dest.ID)
	if err != nil {
		return store.Item{}, errUnread
	}
	for _, id := range folders {
		if id == item.LibraryID {
			return h.place(id)
		}
	}
	return store.Item{}, errNoPlace
}
