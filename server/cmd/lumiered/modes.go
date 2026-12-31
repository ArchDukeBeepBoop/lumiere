package main

import (
	"fmt"
	"log/slog"
	"net/http"
	"os"

	"lumiere-server/internal/api"
	"lumiere-server/internal/config"
	"lumiere-server/internal/leaks"
	"lumiere-server/internal/store"
)

// The other modes of the binary and the request log. Split from main.go for
// the 300-line rule.

// logging is the request log. See api.RequestLog.
func logging(log *slog.Logger, next http.Handler) http.Handler { return api.RequestLog(log, next) }

func home() string {
	dir, _ := os.UserHomeDir()
	return dir
}

// findPrivateNames is the nightly look, asked for by scan.sh: it says how many and where, and
// changes nothing. 0 is none, 1 is some, 3 is not known; 2 is what an older server answers to a
// flag it does not have.
func findPrivateNames(cfg config.Config) int {
	db, err := store.OpenToRead(cfg.DataDir)
	if err != nil {
		fmt.Println("the library could not be opened:", err)
		return 3
	}
	defer db.Close()
	f, err := leaks.Names(db)
	if err != nil {
		fmt.Println("the private names could not be read:", err)
		return 3
	}
	places := leaks.Places(home(), cfg.DataDir)
	for i := range places {
		places[i].Ours = false
	}
	found, unread := leaks.Look(places, f)
	for _, p := range found {
		fmt.Printf("%d in %s\n", p.Names, p.Place)
	}
	if unread > 0 {
		fmt.Printf("%d files could not be read\n", unread)
	}
	switch {
	case len(found) > 0:
		return 1
	case unread > 0:
		return 3
	default:
		return 0
	}
}
