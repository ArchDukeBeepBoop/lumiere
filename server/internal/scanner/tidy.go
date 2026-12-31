package scanner

import (
	"log/slog"
	"time"

	"lumiere-server/internal/store"
)

// tidy is what follows a scan that found something: over the whole catalogue,
// and always given every library, since a file of a library it is not told of
// looks like a file of none.
func tidy(db *store.Store, roots []Root, log *slog.Logger) {
	// Before the orphan pass, which picks up what this hands over.
	if forgotten, handed, err := db.ForgetUnheldLibraries(); err != nil {
		log.Warn("scan: folders no library holds were not cleared", "error", err)
	} else if forgotten+handed > 0 {
		log.Info("scan: forgot folders no library holds", "titles", forgotten, "kept for their history", handed)
	}
	AdoptOrphanFiles(db, roots, log)
	// New folders of videos get a picture now, not at the next daily pass.
	if n, err := db.InheritContainerArt(); err != nil {
		log.Warn("scan: folder pictures failed", "error", err)
	} else if n > 0 {
		log.Info("scan: folders pictured by their first video", "count", n)
	}

	// The three the first scan got wrong, before the rules existed. Cheap and
	// idempotent — see Repair.
	repaired, err := Repair(db.DB, log)
	if err != nil {
		log.Error("scan: repair failed", "error", err)
	}
	// Files written with no parent, and the ones the import left with no
	// library. See relinkLooseFiles.
	// Matroska headers, for the openings and endings a release links to
	// rather than includes. See IndexSegments.
	if _, err := IndexSegments(db, 2000, log); err != nil {
		log.Error("scan: segment index failed", "error", err)
	}
	// Films the film rule made out of clips in plain folder libraries. See
	// unfoldFolderFilms; counted with the repairs so the naming pass follows.
	if unfolded, err := UnfoldFolderFilms(db.DB, roots, log); err != nil {
		log.Error("scan: unfold failed", "error", err)
	} else {
		repaired += unfolded
	}
	// Rows the client already has, changed under it. Recorded so a client
	// that syncs by new ids alone knows to read everything again — see
	// store.MetaRepairedAt.
	if repaired > 0 {
		if err := db.SetMeta(store.MetaRepairedAt, time.Now().UTC().Format(time.RFC3339)); err != nil {
			log.Error("scan: could not record repairs", "error", err)
		}
	}
	if linked, err := RelinkSeasonExtras(db.DB, roots, log); err != nil {
		log.Error("scan: season extras relink failed", "error", err)
	} else if linked > 0 {
		log.Info("scan: season extras relinked", "count", linked)
	}
	if linked, err := RelinkLooseFiles(db.DB, roots); err != nil {
		log.Error("scan: relink failed", "error", err)
	} else if linked > 0 {
		log.Info("scan: filed loose files under their folders", "count", linked)
	}

	// The parentage and numbering repairs the import runs, for the rows this
	// pass just wrote: a scanned episode has a series but a scanned *folder*
	// library has neither, and both are cheap to re-run.
	if err := store.LinkEpisodes(db.DB); err != nil {
		log.Error("scan: linking failed", "error", err)
	}
	if _, err := store.NumberEpisodes(db.DB); err != nil {
		log.Error("scan: numbering failed", "error", err)
	}

	// Counted across the whole catalogue rather than per root, which is the
	// number somebody actually wants. Per-library counting reported 31 while
	// 220 catalogued files were genuinely gone: a file whose path sits outside
	// any current library root — an old mount, a library since removed — was
	// never checked by the walk that would have missed it.
	finish(db, log, func() (int, error) { return CountMissing(db) })

	// Name what was found, without being asked — and what an earlier pass
	// left half-named. This used to run only when the scan added something,
	// on the reasoning that a scan that changed nothing had nothing to look
	// up; but the naming pass itself grows — episode titles were added to it
	// after most of the library had been through — and fifty-four episodes
	// sat under their filenames waiting for a new file to arrive. The pass
	// asks the database what is pending before it asks any provider, so a
	// run with nothing to do costs a few queries and no requests.
	if AfterScan != nil {
		AfterScan(Snapshot().Added + repaired)
	}
}

// finish says the scan is over, and how many files are missing.
func finish(db *store.Store, log *slog.Logger, countMissing func() (int, error)) {
	missing, err := countMissing()
	if err != nil {
		log.Error("scan: could not count missing", "error", err)
		missing = -1
	}
	unresolved, _ := db.UnresolvedLinks()
	update(func(p *Progress) {
		p.Running = false
		p.Library = ""
		p.UnresolvedLinks = unresolved
		if missing >= 0 {
			p.Missing = missing
		}
		p.Ended = time.Now().UTC().Format(time.RFC3339)
	})
}
