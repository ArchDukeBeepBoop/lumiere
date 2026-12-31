package leaks

import (
	"log/slog"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/store"
)

// EveryNight looks once a day, and not while anything plays. It says something only when it
// finds something: a line in the log, and a row in Library Health.
func EveryNight(db *store.Store, places []Place, log *slog.Logger) {
	background.Go("private names", func() {
		wait := 10 * time.Minute
		if last, err := db.LeakReport(); err == nil {
			wait = max(wait, 24*time.Hour-time.Since(last.At))
		}
		for background.Sleep(wait) {
			wait = 24 * time.Hour
			if err := Tonight(db, places, time.Now(), log); err != nil {
				log.Warn("could not look for private names outside the room", "error", err)
				wait = time.Hour
			}
		}
	})
}

// Names is what to look for: the private room's names, without those the main room has too.
func Names(db *store.Store) (*Finder, error) {
	names, err := db.PrivateNames()
	if err != nil {
		return nil, err
	}
	libraries, err := db.PrivateLibraryNames()
	if err != nil {
		return nil, err
	}
	f := NewFinder(names, libraries)
	return f, db.EachOpenName(f.Forget)
}

// Tonight is one look.
func Tonight(db *store.Store, places []Place, now time.Time, log *slog.Logger) error {
	f, err := Names(db)
	if err != nil {
		return err
	}
	report := store.LeakReport{At: now, Names: f.Count}
	if f.Count > 0 {
		found, unread := Look(places, f)
		if report.Unread = unread; unread > 0 {
			log.Warn("some files could not be looked through for private names", "files", unread)
		}
		for _, p := range found {
			report.Found = append(report.Found, store.Leak{At: now, Place: p.Place, Names: p.Names, Hidden: p.Hidden})
			log.Warn("private names found outside the room", "place", p.Place, "names", p.Names, "hidden", p.Hidden)
		}
	}
	return db.SaveLeakReport(report)
}
