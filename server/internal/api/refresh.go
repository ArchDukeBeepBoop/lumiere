package api

import (
	"errors"
	"log/slog"
	"lumiere-server/internal/background"
	"net/http"
	"slices"
	"sync"

	"lumiere-server/internal/scanner"
	"lumiere-server/internal/store"
)

// RefreshHandler is POST /Library/Refresh — "go and look at the disk".
//
// It used to ask the Jellyfin importer to run, which made this server a mirror:
// nothing could appear here that Jellyfin had not catalogued first, and a file
// copied in minutes ago stayed invisible for as long as Jellyfin took to notice.
// Now it runs this server's own scanner over the media roots, so a scan finds
// what is actually on the disk.
//
// The importer still exists and still runs on its timer — it carries the
// artwork, synopses and watch history that a filesystem cannot state. The
// division is now honest: the scanner answers *what exists*, the import answers
// *what it is*.
type RefreshHandler struct {
	Store *store.Store
	Log   *slog.Logger

	// One scan at a time. A second press while one runs is answered with the
	// scan already in flight, rather than two walks competing for one disk.
	mu      sync.Mutex
	running bool
	// The folders the running scan was given.
	reading []scanner.Root

	// Tests put their own scan here.
	run func(*store.Store, []scanner.Root, *slog.Logger)
}

func (h *RefreshHandler) Refresh(w http.ResponseWriter, r *http.Request) {
	if err := h.StartScan(); err != nil {
		h.Log.Error("scan: no roots", "error", err)
		writeJSON(w, http.StatusInternalServerError, errorBody{"no library folders to scan"})
		return
	}
	w.WriteHeader(http.StatusNoContent)
}

// StartScan begins a scan in the background unless one is running — the
// Scan button and the scheduled scan both come through here, so the two can
// never walk the disk at once.
func (h *RefreshHandler) StartScan() error {
	h.mu.Lock()
	defer h.mu.Unlock()
	if h.running {
		h.Log.Info("scan already running")
		return nil
	}
	roots, err := scanner.RootsFrom(h.Store)
	if err != nil {
		return err
	}
	if len(roots) == 0 {
		return errNoRoots
	}
	h.running, h.reading = true, roots

	// Returns at once. A scan is minutes of work; holding the request open
	// would time out on the client long before it finished, and the status
	// endpoint below is how progress is meant to be read.
	background.Go("scan", func() {
		over := false
		// Only a scan that panicked is still marked running here; the mark
		// may already be the next scan's.
		defer func() {
			if over {
				return
			}
			h.mu.Lock()
			h.running, h.reading = false, nil
			h.mu.Unlock()
		}()
		run := h.run
		if run == nil {
			run = scanner.Run
		}
		for ; roots != nil; roots = h.addedSince() {
			run(h.Store, roots, h.Log)
		}
		over = true
	})
	h.Log.Info("scan started", "libraries", len(roots))
	return nil
}

// addedSince is every folder, when one was added while the scan ran: that scan
// never knew of it. Nil when there is nothing more to read, and then the scan is
// over in the same breath, so a folder added next starts one of its own.
func (h *RefreshHandler) addedSince() []scanner.Root {
	h.mu.Lock()
	defer h.mu.Unlock()
	roots, err := scanner.RootsFrom(h.Store)
	if err != nil {
		h.Log.Error("scan: folders added meanwhile not read", "error", err)
	}
	for _, root := range roots {
		if !slices.ContainsFunc(h.reading, func(r scanner.Root) bool {
			return r.LibraryID == root.LibraryID && r.Path == root.Path
		}) {
			h.reading = roots
			h.Log.Info("scan goes on: a folder was added while it ran", "library", root.Name)
			return roots
		}
	}
	h.running, h.reading = false, nil
	return nil
}

var errNoRoots = errors.New("no library folders")

// Scanning says whether a scan is running now.
func (h *RefreshHandler) Scanning() bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	return h.running
}

// Status is GET /Library/Refresh/Status.
//
// Everything the panel draws: which library, how far through, and what has been
// found so far. `Running` alone was enough when this only had to be waited on;
// a progress display needs the counts, and they are the part that makes a long
// scan legible rather than a spinner.
func (h *RefreshHandler) Status(w http.ResponseWriter, r *http.Request) {
	snapshot := scanner.Snapshot()
	snapshot.RepairedAt, _ = h.Store.Meta(store.MetaRepairedAt)
	snapshot.Changed = h.Store.ChangeMarker() + "|" + snapshot.RepairedAt
	writeJSON(w, http.StatusOK, snapshot)
}
