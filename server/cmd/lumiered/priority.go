package main

import (
	"log/slog"

	"lumiere-server/internal/background"
)

// runBelowThePlayer lowers the whole server's priority so the player on this
// Mac is served first. See background.LowerPriority.
func runBelowThePlayer(log *slog.Logger) {
	if err := background.LowerPriority(); err != nil {
		log.Warn("could not lower the server's priority", "error", err)
	}
}
