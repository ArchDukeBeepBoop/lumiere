package scanner

import (
	"fmt"
	"log/slog"
	"os"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/media"
	"lumiere-server/internal/store"
)

const (
	// betweenFiles leaves the disk to whoever is browsing.
	betweenFiles = 25 * time.Millisecond
	savedAtOnce  = 100
	// tooManyUnread in a row is a drive that went, not that many broken files.
	tooManyUnread = 20
)

// KeepFilesChecked looks at every video's file once, for parts that never arrived, then at what
// is new. It works while Lumiere is in use and nothing plays.
func KeepFilesChecked(db *store.Store, log *slog.Logger) {
	background.Go("whole files", func() {
		for wait := 2 * time.Minute; background.Sleep(wait); wait = 5 * time.Minute {
			if !background.WaitUntilInUse() {
				return
			}
			checkFiles(db, log, betweenFiles)
		}
	})
}

// checkFiles looks again at the incomplete files that changed, then at those never looked at.
func checkFiles(db *store.Store, log *slog.Logger, pause time.Duration) {
	incomplete, err := db.IncompleteFiles()
	if err != nil {
		log.Warn("whole files: the list could not be read", "error", err)
		return
	}
	var again []store.FileCheck
	for _, c := range incomplete {
		if now := versionOf(c.Path); now != "" && now != c.Fingerprint {
			again = append(again, c)
		}
	}
	fresh, err := db.FilesToCheck()
	if err != nil {
		log.Warn("whole files: the list could not be read", "error", err)
		return
	}
	lookAt(db, log, append(again, fresh...), pause)
}

func lookAt(db *store.Store, log *slog.Logger, files []store.FileCheck, pause time.Duration) {
	var seen []store.FileCheck
	looked, unread, inARow, broken := 0, 0, 0, 0
	save := func() bool {
		if err := db.SaveFileChecks(seen); err != nil {
			log.Warn("whole files: could not be written down", "error", err)
			return false
		}
		seen = seen[:0]
		return true
	}
	if len(files) > 0 {
		defer background.Working("Checking that videos are whole")()
	}
	for _, c := range files {
		if !background.Sleep(pause) || !background.InUse() || inARow == tooManyUnread {
			break
		}
		version := versionOf(c.Path)
		missing, err := media.Missing(c.Path)
		// Written to while it was read: the next look has it.
		if err != nil || version == "" || version != versionOf(c.Path) {
			unread++
			if !media.IsGone(err) {
				inARow++
			}
			continue
		}
		looked, inARow = looked+1, 0
		if missing != "" {
			broken++
			log.Info("whole files: a video is not all there", "item", c.ID, "missing", missing)
		}
		c.Fingerprint, c.Missing = version, missing
		if seen = append(seen, c); (missing != "" || len(seen) == savedAtOnce) && !save() {
			return
		}
	}
	if save() && looked > 0 {
		log.Info("whole files: looked at", "files", looked, "incomplete", broken, "unread", unread, "left", len(files)-looked-unread)
	}
}

// versionOf tells one state of a file from another, "" for a file that can't be asked.
func versionOf(path string) string {
	info, err := os.Stat(path)
	if err != nil {
		return ""
	}
	return fmt.Sprintf("%d:%d", info.Size(), info.ModTime().Unix())
}
