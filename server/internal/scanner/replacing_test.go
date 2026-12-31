package scanner

import (
	"fmt"
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"testing"
)

// A library that was scanned once, long ago, for the tests of what replaces a file in it.

const longAgo = "2024-03-01T10:00:00Z"

func lasting(seconds float64) string {
	return fmt.Sprintf(`{"format":{"format_name":"matroska,webm","duration":"%.1f"}}`, seconds)
}

func converting(t *testing.T, files ...string) (*Scanner, fakeProbe, string) {
	t.Helper()
	s, root := testScanner(t), makeTree(t, files...)
	probe := newFakeProbe(t, lasting(1400))
	s.FFprobe = probe.tool
	scanFor(t, s, root)
	change(t, s, `UPDATE item SET date_created = '`+longAgo+`'`)
	return s, probe, root
}

func scanFor(t *testing.T, s *Scanner, root string) {
	t.Helper()
	s.BeginPass()
	if _, err := s.ScanLibrary("lib", root, nil); err != nil {
		t.Fatal(err)
	}
	s.FinishPass()
	if _, err := Repair(s.Store.DB, slog.New(slog.NewTextHandler(io.Discard, nil))); err != nil {
		t.Fatal(err)
	}
}

func change(t *testing.T, s *Scanner, query string, args ...any) {
	t.Helper()
	if _, err := s.Store.DB.Exec(query, args...); err != nil {
		t.Fatal(err)
	}
}

func ask(t *testing.T, s *Scanner, query string, args ...any) string {
	t.Helper()
	var got string
	if err := s.Store.DB.QueryRow(query, args...).Scan(&got); err != nil {
		t.Fatalf("%s: %v", query, err)
	}
	return got
}

func put(t *testing.T, root, name string, size int) {
	t.Helper()
	path := filepath.Join(root, name)
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		t.Fatal(err)
	}
	if err := os.WriteFile(path, make([]byte, size), 0o644); err != nil {
		t.Fatal(err)
	}
}

func drop(t *testing.T, root, name string) {
	t.Helper()
	if err := os.RemoveAll(filepath.Join(root, name)); err != nil {
		t.Fatal(err)
	}
}

const smaller = int(minimumMediaBytes) + 1000

const added = `SELECT date_created FROM item WHERE path LIKE '%' || ?`
