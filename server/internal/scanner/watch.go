package scanner

import (
	"hash/fnv"
	"io/fs"
	"log/slog"
	"lumiere-server/internal/background"
	"os"
	"path/filepath"
	"strconv"
	"time"
)

// Watching the disk, so media that appears is found in a minute rather than at
// the next scheduled scan.
//
// By polling directory modification times, not by watching the filesystem. That
// sounds like the lazy choice and is the measured one: this library is 7,794
// directories and stat-ing all of them takes **0.23 seconds**, while the two
// real alternatives are worse. kqueue needs a file descriptor per directory —
// 7,794 of them, against a default limit of 256. FSEvents is the right macOS
// API and needs cgo, which this server has avoided everywhere else, including
// its SQLite driver.
//
// A directory's mtime changes when an entry is added, removed or renamed inside
// it. That is exactly the set of events this is for, and it is why file
// contents are never read: a film being written to does not move, and a film
// that appears does.
type Watcher struct {
	Roots    func() ([]Root, error)
	Log      *slog.Logger
	Interval time.Duration
	// Settle is how long the tree must stop changing before a scan is asked
	// for. A 40 GB copy takes minutes and changes its directory's mtime the
	// whole way; scanning halfway through finds a file that is still arriving
	// and probes a truncated container.
	Settle time.Duration
	// OnChange reports whether it took the work. False means busy — something
	// is playing, or a scan is already running — and the change stays pending
	// so the next tick offers it again. Dropping it instead would mean new
	// media waits for the scheduled scan after all, which is the thing this
	// exists to avoid.
	OnChange func() bool
}

func (w *Watcher) Start() {
	if w.Interval <= 0 {
		w.Interval = 45 * time.Second
	}
	if w.Settle <= 0 {
		w.Settle = 45 * time.Second
	}
	background.Go("watcher", func() { w.loop() })
}

// watchState is the fingerprint as last scanned, and as last seen. They differ
// while a change is pending — either still settling, or offered and refused.
type watchState struct {
	scanned, seen uint64
	seenAt        time.Time
	started       bool
}

func (w *Watcher) loop() {
	var st watchState
	for background.Sleep(w.Interval) {
		w.step(&st)
	}
}

// step is one look at the disk.
func (w *Watcher) step(st *watchState) {
	// Nothing is using Lumiere: the drive is left alone. Walking every folder
	// every 45 seconds kept a removable drive spinning, seeking and its CPU
	// busy for an app no one had open. The first look after use resumes
	// compares against the last scanned fingerprint, so what changed while
	// resting is found then. See background.InUse.
	if !background.InUse() {
		return
	}
	roots, err := w.Roots()
	if err != nil {
		return
	}
	print, ok := fingerprint(roots)
	if !ok {
		// A root could not be read. On this machine the library lives on an
		// external volume, and an unmounted drive makes every root vanish
		// at once — which is indistinguishable, from here, from someone
		// deleting their entire library. Doing nothing is the only safe
		// reading, and it is why this returns rather than scans.
		return
	}
	if !st.started {
		st.scanned, st.seen, st.started = print, print, true
		return
	}
	if print != st.seen {
		st.seen, st.seenAt = print, time.Now()
		return
	}
	if print == st.scanned || time.Since(st.seenAt) < w.Settle {
		return
	}
	if w.OnChange == nil || !w.OnChange() {
		return
	}
	w.Log.Info("disk changed; scanning", "settled_for", w.Settle.String())
	st.scanned = print
}

// fingerprint hashes every directory's path and modification time.
//
// Directories only. Hashing files would be 45,000 more stats for no more
// information: a file cannot appear without changing the mtime of the directory
// holding it.
//
// Returns false if any root is unreadable, which the caller must treat as "do
// not know" rather than "nothing there".
func fingerprint(roots []Root) (uint64, bool) {
	h := fnv.New64a()
	for _, root := range roots {
		info, err := os.Stat(root.Path)
		if err != nil || !info.IsDir() {
			return 0, false
		}
		err = filepath.WalkDir(root.Path, func(path string, d fs.DirEntry, err error) error {
			if err != nil {
				// A single unreadable subdirectory is survivable — a permissions
				// oddity in one folder should not stop the whole watch — so it
				// is skipped rather than failing the pass. An unreadable *root*
				// is handled above, where it means something else entirely.
				if d != nil && d.IsDir() {
					return fs.SkipDir
				}
				return nil
			}
			if !d.IsDir() {
				return nil
			}
			stat, err := d.Info()
			if err != nil {
				return nil
			}
			h.Write([]byte(path))
			h.Write([]byte(strconv.FormatInt(stat.ModTime().UnixNano(), 10)))
			return nil
		})
		if err != nil {
			return 0, false
		}
	}
	return h.Sum64(), true
}
