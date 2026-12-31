package scanner

import (
	"log/slog"
	"lumiere-server/internal/background"
	"strconv"
	"strings"
	"time"

	"lumiere-server/internal/store"
)

// RepairVersion is bumped whenever a step is added to Repair. A server that
// starts on a database last repaired by an older set runs the pass once, at
// once, instead of waiting for the next scan — which only comes when the app
// syncs, and so a fix could sit installed and unapplied for days.
//
//	1  seating episodes that had no season (seat.go)
//	5  remakes filed apart from their originals (splityears.go)
//	6  named specials into Specials; files' titles over shifted ones (specialsreseat.go)
//	7  seasons identification renamed after their show (store/seasonnames.go)
//	8  absolute numbers the import misread (absolute.go); a Season folder's
//	   strays named for an earlier season (followfolders.go)
//	9  shows joined by the start of a folder's name (splitnames.go)
//	10 videos taken out of shows made from their folder (foldershows.go)
//	11 episodes given their season's number (dashednumbers.go); titles wearing an
//	   earlier match's description (store/rematch.go)
//	12 seasons listed twice or under a wrong number (store/seasonrows.go);
//	   episodes whose show is gone (lostshows.go)
//	13 shows and seasons as old as their first episode, not as their folder
const RepairVersion = 13

const metaRepairVersion = "repair_version"

// RepairIfNew runs Repair in the background when this build's repairs have
// not yet run on this database, and records that they have. Changes are
// announced to the app the way a scan's are, so it re-reads what moved.
func RepairIfNew(db *store.Store, log *slog.Logger) {
	// Containers named by their extension, checked once. See containers.go.
	background.Go("repairs", func() { RecheckContainers(db, log) })
	// Chapters the import carried and the database lost. See chapters.go.
	background.Go("repairs", func() {
		// Reading chapters opens every new file; it waits for use like the
		// rest of the drive work. See background.InUse.
		if background.WaitUntilInUse() {
			ReadMissingChapters(db, log)
		}
	})
	done, _ := db.Meta(metaRepairVersion)
	if n, err := strconv.Atoi(done); err == nil && n >= RepairVersion {
		return
	}
	background.Go("repairs", func() {
		var changed int
		err := whenFree(func() (err error) {
			changed, err = Repair(db.DB, log)
			return err
		})
		if err != nil {
			log.Error("startup repair failed", "error", err)
			return
		}
		if changed > 0 {
			db.SetMeta(store.MetaRepairedAt, time.Now().UTC().Format(time.RFC3339))
		}
		db.SetMeta(metaRepairVersion, strconv.Itoa(RepairVersion))
		log.Info("startup repair complete", "version", RepairVersion, "changed", changed)
	})
}

// busyPause is how long a pass waits before asking a busy database again.
var busyPause = 2 * time.Second

// whenFree runs a pass again when another writer got in its way. A pass that
// reads and then writes is refused at once if anything was written between,
// whatever the busy timeout: only starting over helps. At startup two others
// write, and the repair was dropped until the next scan. Safe to repeat, since
// Repair runs after every scan as it is.
func whenFree(pass func() error) error {
	err := pass()
	for tries := 1; tries < 10 && err != nil && strings.Contains(err.Error(), "database is locked"); tries++ {
		if !background.Sleep(busyPause) {
			return err
		}
		err = pass()
	}
	return err
}
