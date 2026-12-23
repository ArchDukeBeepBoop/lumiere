package api

import (
	"io"
	"log/slog"
	"path/filepath"
	"testing"
	"time"

	"lumiere-server/internal/scanner"
	"lumiere-server/internal/store"
)

func TestRegressionALibraryAddedWhileAScanRunsIsReadToo(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	add := func(name string) {
		if _, err := s.CreateLibrary(name, "movies", []string{t.TempDir()}); err != nil {
			t.Fatal(err)
		}
	}
	passes, carryOn := make(chan int, 9), make(chan bool)
	h := &RefreshHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil)),
		run: func(_ *store.Store, roots []scanner.Root, _ *slog.Logger) { passes <- len(roots); <-carryOn }}
	next := func() int {
		select {
		case n := <-passes:
			return n
		case <-time.After(5 * time.Second):
			t.Fatal("no scan ran")
			return 0
		}
	}
	idle := func() {
		for end := time.Now().Add(5 * time.Second); h.Scanning(); time.Sleep(time.Millisecond) {
			if time.Now().After(end) {
				t.Fatal("the scan never ended")
			}
		}
	}

	add("Films")
	h.StartScan()
	if n := next(); n != 1 {
		t.Fatalf("the first scan was given %d folders", n)
	}
	add("Shows")
	h.StartScan()
	carryOn <- true
	if n := next(); n != 2 {
		t.Fatalf("the scan went on with %d folders, not both", n)
	}
	// Scan pressed again with nothing new asks for no third pass.
	h.StartScan()
	carryOn <- true
	idle()
	if len(passes) != 0 {
		t.Fatal("scanned again with nothing new to read")
	}

	h.StartScan()
	next()
	carryOn <- true
	idle()
}
