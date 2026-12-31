package api

import (
	"sync"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/scanner"
	"lumiere-server/internal/store"
)

// diskPatience is how long a title's page waits for what only the disk can tell. A drive that
// has stopped takes ten seconds to turn again, and every page did.
var diskPatience = 700 * time.Millisecond

// besideNow holds the titles being looked at, so a second page doesn't start a second look.
var besideNow sync.Map

// fromDisk is a file's tracks with what the disk adds. When it answers too late, the page goes
// without, and has them the next time it is opened.
func (h ItemsHandler) fromDisk(item store.Item, known []store.Stream) []store.Stream {
	if _, busy := besideNow.LoadOrStore(item.ID, true); busy {
		return known
	}
	found := make(chan []store.Stream, 1)
	background.Go("a file and its folder", func() {
		defer besideNow.Delete(item.ID)
		found <- h.readBeside(item, known)
	})
	select {
	case streams := <-found:
		return streams
	case <-time.After(diskPatience):
		return known
	}
}

// readBeside reads the tracks of a file never read, so the player has tracks to name and a TV
// has formats to check before it tries; and finds subtitle files beside the video: an MP4 with
// an .srt in its folder gets that subtitle offered like any other.
func (h ItemsHandler) readBeside(item store.Item, streams []store.Stream) []store.Stream {
	if len(streams) == 0 {
		if tool := findFFprobe(); tool != "" {
			if rows, err := scanner.ProbeStreams(tool, item.Path); err == nil && len(rows) > 0 {
				h.Store.WriteStreams(item.ID, rows)
				streams = h.readAgain(item.ID, streams)
			}
		}
	}
	if h.Store.LinkSidecarSubtitles(item.ID, item.Path, streams) {
		streams = h.readAgain(item.ID, streams)
	}
	return streams
}

// readAgain keeps the tracks it had when they can't be read again.
func (h ItemsHandler) readAgain(id string, had []store.Stream) []store.Stream {
	if streams, err := h.Store.Streams(id); err == nil {
		return streams
	}
	return had
}

var findFFprobe = scanner.FindFFprobe
