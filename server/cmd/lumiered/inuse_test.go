package main

import (
	"net/http"
	"net/http/httptest"
	"testing"

	"lumiere-server/internal/background"
)

// A signed-in request wakes the drive's background work.
func TestASignedInRequestCountsAsUse(t *testing.T) {
	background.Forget()
	if background.InUse() {
		t.Fatal("in use before anything asked")
	}
	countsAsUse(http.NotFoundHandler()).ServeHTTP(httptest.NewRecorder(), httptest.NewRequest("GET", "/Items", nil))
	if !background.InUse() {
		t.Error("a signed-in request did not count as use")
	}
}
