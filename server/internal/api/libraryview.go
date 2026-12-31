package api

import (
	"log/slog"
	"sync"
	"time"

	"lumiere-server/internal/store"
)

// The library each item belongs to. Items carry the id of the folder they were
// found in; apps know a library by the id UserViews lists, and by that whether
// it is private. Kept in memory because ToWire asks for every row, so every
// change to the libraries has to read it again.
var libraryViews struct {
	sync.RWMutex
	byFolder map[string]string
}

// WaitForLibraryViews is LoadLibraryViews until it succeeds, before anything is answered:
// without it the apps can't tell which titles are private.
func WaitForLibraryViews(s *store.Store, log *slog.Logger) {
	for wait := time.Second; ; wait = min(2*wait, 30*time.Second) {
		err := LoadLibraryViews(s)
		if err == nil {
			return
		}
		log.Error("which library each title is in could not be read; trying again", "error", err)
		time.Sleep(wait)
	}
}

// LoadLibraryViews reads which library each folder is in. When it can't, what
// was read last stands.
func LoadLibraryViews(s *store.Store) error {
	rows, err := s.DB.Query(`SELECT folder_id, view_id FROM library_folder`)
	if err != nil {
		return err
	}
	defer rows.Close()
	m := map[string]string{}
	for rows.Next() {
		var folder, view string
		if err := rows.Scan(&folder, &view); err != nil {
			return err
		}
		m[folder] = view
	}
	if err := rows.Err(); err != nil {
		return err
	}
	libraryViews.Lock()
	libraryViews.byFolder = m
	libraryViews.Unlock()
	return nil
}

// LibraryView is the view id for a folder id, or the folder id itself.
func LibraryView(folderID string) string {
	if folderID == "" {
		return ""
	}
	libraryViews.RLock()
	defer libraryViews.RUnlock()
	if v, ok := libraryViews.byFolder[folderID]; ok {
		return v
	}
	return folderID
}
