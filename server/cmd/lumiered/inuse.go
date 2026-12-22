package main

import (
	"net/http"

	"lumiere-server/internal/background"
)

// countsAsUse marks every signed-in request as use: the drive's background
// work runs only while some Lumiere app is. LumiereControl's health checks are
// not signed in and never reach this. See background.InUse.
func countsAsUse(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		background.Used()
		next.ServeHTTP(w, r)
	})
}
