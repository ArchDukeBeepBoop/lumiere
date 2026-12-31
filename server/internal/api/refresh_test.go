package api

import (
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
	h := &RefreshHandler{Store: s, Log: slog.New(slog.DiscardHandler),
		run: func(_ *store.Store, roots, _ []scanner.Root, _ *slog.Logger) { passes <- len(roots); <-carryOn }}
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

// regression: Scan pressed while only the changed libraries were being read was
// answered with that scan, and the rest were never looked at.
func TestRegressionAWholeScanAskedForDuringAPartialOneFollowsIt(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	for _, name := range []string{"Films", "Shows", "Clips"} {
		if _, err := s.CreateLibrary(name, "movies", []string{t.TempDir()}); err != nil {
			t.Fatal(err)
		}
	}
	roots, err := scanner.RootsFrom(s)
	if err != nil || len(roots) != 3 {
		t.Fatalf("%d folders (%v), want 3", len(roots), err)
	}
	type pass struct{ read, all int }
	passes, carryOn := make(chan pass, 9), make(chan bool)
	h := &RefreshHandler{Store: s, Log: slog.New(slog.DiscardHandler),
		run: func(_ *store.Store, read, all []scanner.Root, _ *slog.Logger) {
			passes <- pass{len(read), len(all)}
			<-carryOn
		}}
	next := func(want pass) {
		t.Helper()
		select {
		case got := <-passes:
			if got != want {
				t.Fatalf("read %d of %d, want %d of %d", got.read, got.all, want.read, want.all)
			}
		case <-time.After(5 * time.Second):
			t.Fatal("no scan ran")
		}
	}
	h.ScanChanged(roots[:1])
	next(pass{1, 3})
	h.StartScan()
	carryOn <- true
	next(pass{3, 3})
	// Pressed again during the whole one, there is nothing more to read.
	h.StartScan()
	carryOn <- true
	for end := time.Now().Add(5 * time.Second); h.Scanning(); time.Sleep(time.Millisecond) {
		if time.Now().After(end) {
			t.Fatal("the scan never ended")
		}
	}
	if len(passes) != 0 {
		t.Fatal("scanned a third time")
	}
}
