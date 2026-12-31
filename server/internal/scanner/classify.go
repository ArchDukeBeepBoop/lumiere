// Package scanner builds the library from the files on disk, and repairs what earlier
// versions of it got wrong (repair.go, repairversion.go).
//
// A folder that cannot be read is never a folder with nothing in it: a drive that failed to
// come up would empty the library. Only a file that is gone while its drive is there is
// removed, and its watch history is kept (refresh.go, reconcile.go).
package scanner

import (
	"crypto/sha256"
	"encoding/hex"
	"path/filepath"
	"strings"
)

// MediaExtensions are the containers this server will serve.
//
// A list rather than "anything with a video stream", because the alternative is
// probing every file in a media tree to find out it is a `.nfo`. These are what
// the library actually holds; anything else is not media this app can play.
var MediaExtensions = map[string]bool{
	".mkv": true, ".mp4": true, ".m4v": true, ".avi": true, ".mov": true,
	".wmv": true, ".ts": true, ".m2ts": true, ".webm": true, ".flv": true,
	".mpg": true, ".mpeg": true, ".ogv": true, ".rmvb": true, ".divx": true,
}

// IsMedia reports whether a path is a file this server would serve.
//
// Hidden files and macOS resource forks are excluded by name: a media tree on a
// Mac is full of `._Show.mkv` files that are four kilobytes of metadata and
// would otherwise be catalogued as episodes.
func IsMedia(path string) bool {
	name := filepath.Base(path)
	if strings.HasPrefix(name, ".") {
		return false
	}
	return MediaExtensions[strings.ToLower(filepath.Ext(name))]
}

// ItemID is the id a scanned file gets.
//
// Derived from the path so it is stable: the same file scanned twice is the same
// item, without a lookup table, and a scan that runs while the previous one is
// still being read cannot produce a second copy of anything.
//
// Jellyfin's ids are its own GUIDs, and these are hashes of paths — they share
// a namespace but cannot collide in practice, and a file that Jellyfin *also*
// knows about is matched by path before an id is ever generated. See
// `Reconcile`.
func ItemID(path string) string {
	sum := sha256.Sum256([]byte(path))
	return hex.EncodeToString(sum[:16])
}
