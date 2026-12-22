package main

import (
	"log/slog"
	"os"

	"lumiere-server/internal/logfile"
	"lumiere-server/internal/logsafe"
	"lumiere-server/internal/store"
)

// newLogger writes to the log file and stderr. Private libraries' paths never
// reach either. See `logsafe`.
func newLogger(dataDir string) *slog.Logger {
	return slog.New(logsafe.New(slog.NewTextHandler(logfile.Tee(os.Stderr, dataDir),
		&slog.HandlerOptions{Level: slog.LevelInfo})))
}

// hidePrivatePaths tells the log which folders are private, once the library
// is open. The app changing the set updates it again (`PrivateHandler`).
func hidePrivatePaths(db *store.Store) {
	logsafe.SetPrivateRoots(db.PrivateRoots())
	logsafe.SetPrivateNames(db.PrivateLibraryNames())
}
