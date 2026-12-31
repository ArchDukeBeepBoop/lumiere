package scanner

import (
	"log/slog"
	"sync"
	"time"

	"lumiere-server/internal/store"
)

// Progress is what a scan says about itself while it runs.
//
// Reported per library rather than as one number, because that is the shape the
// work actually has and the shape the panel draws: nine libraries, each with a
// count that means something, instead of a bar whose percentage is an average of
// nine unrelated things.
type Progress struct {
	Running bool   `json:"Running"`
	Library string `json:"Library,omitempty"`
	// Index and Total are which library, of how many.
	Index int `json:"Index,omitempty"`
	Total int `json:"Total,omitempty"`
	// Added is the running count across the whole pass, which is the number
	// somebody pressing Scan is waiting to hear.
	Added   int `json:"Added"`
	Files   int `json:"Files"`
	Missing int `json:"Missing"`
	Moved   int `json:"Moved"`
	Removed int `json:"Removed"`
	// UnresolvedLinks are episodes whose release links an opening or ending
	// the library does not have. See store.UnresolvedLinks.
	UnresolvedLinks int `json:"UnresolvedLinks"`
	Probed          int `json:"Probed"`
	// RepairedAt is when a pass last rewrote rows a client may already hold.
	// Filled in by the status handler from the store, not by the pass.
	RepairedAt string `json:"RepairedAt,omitempty"`
	// Changed moves whenever watch state or the catalogue does, from any
	// writer. Clients poll it cheaply and sync only when it moves. Filled in
	// by the status handler, like RepairedAt.
	Changed string `json:"Changed,omitempty"`
	Started string `json:"Started,omitempty"`
	Ended   string `json:"Ended,omitempty"`
	// Error is set where a library could not be read at all — an unmounted
	// volume, most often. Reported rather than thrown away, because "the drive
	// is not there" is the answer somebody is looking for.
	Error string `json:"Error,omitempty"`
}

var progress struct {
	sync.Mutex
	current Progress
}

// Snapshot is the progress as it stands, for the status endpoint.
func Snapshot() Progress {
	progress.Lock()
	defer progress.Unlock()
	return progress.current
}

func update(change func(*Progress)) {
	progress.Lock()
	defer progress.Unlock()
	change(&progress.current)
}

// Root is one library to scan.
type Root struct {
	LibraryID string
	Path      string
	Name      string
}

// AfterScan is called once a pass has finished, with what it added.
//
// The naming pass hangs off this rather than being called by the same button:
// what a scan finds is exactly what has no description and no artwork, so the
// two belong together — and a person who pressed Scan should not have to know
// that naming is a second step.
var AfterScan func(added int)

// Run scans every library in turn, and tidies up after.
//
// Sequentially, and that is a decision rather than a simplification: the work is
// disk-bound on one volume, so two libraries at once is two sets of seeks
// competing for the same head, and the probe is a subprocess per file. One at a
// time is both faster here and the only version whose progress means anything.
func Run(db *store.Store, roots []Root, log *slog.Logger) { RunChanged(db, roots, roots, log) }

// RunChanged scans only the libraries whose folders changed, out of all of them.
// One that found nothing leaves the tidying, most of the work, to the next whole
// scan.
func RunChanged(db *store.Store, changed, all []Root, log *slog.Logger) {
	tool := FindFFprobe()
	if tool == "" {
		log.Info("scan: no ffprobe; runtimes and codecs will be left to the import")
	}
	scanner := &Scanner{Store: db, Log: log, FFprobe: tool}
	whole, before := len(changed) == len(all), Snapshot()

	update(func(p *Progress) {
		*p = Progress{
			Running: true, Total: len(changed),
			Started: time.Now().UTC().Format(time.RFC3339),
			// What is on disk is said of everything, not of what was read.
			Files: scanner.filesIn(unread(all, changed)),
		}
	})

	found := scanner.readLibraries(changed, all)
	if !whole && !found {
		finish(db, log, func() (int, error) {
			if before.Ended == "" || Snapshot().Missing > 0 {
				return CountMissing(db)
			}
			return before.Missing, nil
		})
		return
	}
	tidy(db, all, log)
}

// readLibraries reads each of these, and says whether anything came of it.
func (s *Scanner) readLibraries(roots, all []Root) (found bool) {
	s.BeginPass()
	for index := 0; index < len(roots); index++ {
		root := roots[index]
		update(func(p *Progress) { p.Index, p.Total, p.Library = index+1, len(roots), root.Name })
		found = s.readLibrary(root) || found
		if index == len(roots)-1 {
			// A file missing here may have gone to a library that was not
			// read: moved during the scan, or copied over and then deleted.
			roots = append(roots, s.whereTheyWent(unread(all, roots))...)
		}
	}
	// What every library left missing, now that all have been read. A file
	// moved between two libraries is found here, not in either.
	if moved, removed, missing := s.FinishPass(); moved+removed+missing > 0 {
		s.Log.Info("scan: settled across libraries", "moved", moved, "removed", removed, "missing", missing)
		found = found || moved+removed > 0
		update(func(p *Progress) {
			p.Moved += moved
			p.Removed += removed
			p.Missing += missing
			p.Added -= moved
		})
	}
	return found
}

func (s *Scanner) readLibrary(root Root) (found bool) {
	// Counts carried from the libraries already done, so the running total
	// reported mid-library is the whole pass rather than this one.
	done := Snapshot()

	result, err := s.ScanLibrary(root.LibraryID, root.Path, func(partial Result) {
		update(func(p *Progress) {
			p.Files = done.Files + partial.Files
			p.Added = done.Added + partial.Added
			p.Probed = done.Probed + partial.Probed
		})
	})
	if err != nil {
		s.Log.Info("scan: skipped", "library", root.Name, "error", err)
		update(func(p *Progress) { p.Error = root.Name + ": " + err.Error() })
		return false
	}
	if isMusicLibrary(s.Store, root.LibraryID) {
		if music, err := s.ScanMusic(root.LibraryID, root.Path); err != nil {
			s.Log.Info("music scan: skipped", "library", root.Name, "error", err)
		} else {
			s.Log.Info("music scanned", "library", root.Name, "tracks", music.Files,
				"added", music.Added, "moved", music.Moved, "removed", music.Removed)
			result.Added += music.Added
			result.Removed += music.Removed
			result.Moved += music.Moved
		}
	}
	s.Log.Info("scanned", "library", root.Name, "files", result.Files,
		"added", result.Added, "probed", result.Probed, "missing", result.Missing,
		"moved", result.Moved, "removed", result.Removed)

	update(func(p *Progress) {
		p.Files = done.Files + result.Files
		p.Added = done.Added + result.Added
		p.Probed = done.Probed + result.Probed
		p.Missing = done.Missing + result.Missing
		p.Moved = done.Moved + result.Moved
		p.Removed = done.Removed + result.Removed
	})
	// A moved file counts one less as added, so the two are asked apart.
	return result.Added != 0 || result.Moved+result.Removed+result.Reread > 0
}
