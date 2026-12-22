package main

import (
	"io"
	"log/slog"
	"net/http"
	"path/filepath"
	"testing"

	"lumiere-server/internal/api"
	"lumiere-server/internal/store"
)

// regression: "GET /Lumiere/Collections/{id}/Shelves" clashed with
// ".../NextAfter/{id}" and the server panicked at start; only the release's
// end-to-end run caught it (2026-12-16). Every collection route registers.
func TestCollectionRoutesRegisterWithoutAClash(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer func() {
		if r := recover(); r != nil {
			t.Fatalf("routes clash: %v", r)
		}
	}()
	registerContainers(http.NewServeMux(), s, api.ItemsHandler{Store: s}, t.TempDir(), slog.New(slog.NewTextHandler(io.Discard, nil)))
}
