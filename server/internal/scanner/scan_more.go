package scanner

import (
	"database/sql"
	"os"
	"path/filepath"
	"time"
)

// Split from scan.go for the 300-line rule.

// displayName is what the item is called before anything has scraped it.
//
// The filename for an episode, because that is what distinguishes one from
// another before numbering is known; the cleaned title for anything else.
func displayName(file Found) string {
	base := filepath.Base(file.Path)
	name := base[:len(base)-len(filepath.Ext(base))]
	if file.Layout.Kind == KindMovie && file.Layout.Title != "" {
		return file.Layout.Title
	}
	cleaned, _ := CleanTitle(name)
	if cleaned == "" {
		return name
	}
	return cleaned
}

// addedAt is when this file should count as having arrived.
//
// The file's own timestamp, not the scan's. A scanner that stamps `now` says
// every file it has just noticed is new — which is false for the ten-year-old
// extras that were simply never catalogued, and it is exactly what pushed a
// week's real additions off the front of every Latest shelf.
//
// The scan's clock is the fallback, for a filesystem that reports no time at
// all. Rare, and better than a null nothing can sort by.
func addedAt(file Found) string {
	if file.Modified.IsZero() {
		return time.Now().UTC().Format(time.RFC3339)
	}
	return file.Modified.UTC().Format(time.RFC3339)
}

// folderDate is when a container should count as having arrived.
//
// The directory's own timestamp. The scan's clock is only used where there is
// no directory to ask — see `addedAt`, which makes the same trade for files and
// for the same reason.
func folderDate(path string) string {
	if path != "" {
		if info, err := os.Stat(path); err == nil {
			return info.ModTime().UTC().Format(time.RFC3339)
		}
	}
	return time.Now().UTC().Format(time.RFC3339)
}

// freeID is the file's id, or another where that one is a video that has since moved to another
// name: the file was taken for it, and left out.
func freeID(tx *sql.Tx, path string) (string, error) {
	for id, more := ItemID(path), path; ; {
		var held bool
		if err := tx.QueryRow(`SELECT EXISTS (SELECT 1 FROM item WHERE id = ? AND path IS NOT ?)`, id, path).Scan(&held); err != nil || !held {
			return id, err
		}
		more += "+"
		id = ItemID(more)
	}
}

// layoutIn is a file's place as its library reads it. Only a library that has a view is declared
// as anything: for a bare root, as the tests build, the film rule stands.
func (s *Scanner) layoutIn(libraryID, root, kind string, declared bool, path string, layout Layout) Layout {
	if kind == "tvshows" {
		return televisionFolder(root, path, layout)
	}
	if !declared || !plainFolders(kind) {
		return layout
	}
	layout = plainFolderFile(path, layout)
	if layout.Kind == KindEpisode {
		if among, err := amongLooseVideos(s.Store.DB, libraryID, path); err == nil && among {
			title, year := looseTitle(path)
			return Layout{Kind: KindLoose, Title: title, Year: year}
		}
	}
	return layout
}

// mediaSiblings counts the media files in a file's directory, itself included.
func mediaSiblings(path string) int {
	entries, err := os.ReadDir(filepath.Dir(path))
	if err != nil {
		return 1
	}
	count := 0
	for _, entry := range entries {
		if !entry.IsDir() && IsMedia(entry.Name()) {
			count++
		}
	}
	return count
}
