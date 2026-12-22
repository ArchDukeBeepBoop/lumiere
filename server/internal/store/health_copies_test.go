package store

import "testing"

// Regression: identical copies of a video (same bytes, different names) went
// unreported — 11 copies, 7 GB, in the private libraries on 2026-12-14 — and
// every sample lacked its library, so the app could not keep a private one out
// of the report outside the private room.
func TestRegressionIdenticalCopiesAreReportedWithTheirLibrary(t *testing.T) {
	s := testStore(t)
	exec := func(q string, args ...any) {
		t.Helper()
		if _, err := s.DB.Exec(q, args...); err != nil {
			t.Fatal(err)
		}
	}
	exec(`INSERT INTO library_folder (view_id, folder_id) VALUES ('view-p', 'folder-p')`)
	add := func(id, path string, size, ticks int64) {
		exec(`INSERT INTO item (id, type, name, is_folder, path, size, runtime_ticks, library_id)
		      VALUES (?, 'Video', ?, 0, ?, ?, ?, 'folder-p')`, id, id, path, size, ticks)
	}
	add("a", "/m/one/clip.mp4", 7_000_000_000, 600)
	add("b", "/m/two/clip copy.mp4", 7_000_000_000, 600)
	add("c", "/m/three/other.mp4", 7_000_000_000, 601) // same size, different length: not a copy
	add("d", "/m/four/alone.mp4", 5, 5)

	issues, err := s.Health()
	if err != nil {
		t.Fatal(err)
	}
	var found *HealthIssue
	for i := range issues {
		if issues[i].Kind == "DuplicateCopies" {
			found = &issues[i]
		}
	}
	if found == nil || found.Count != 1 || len(found.Samples) != 1 {
		t.Fatalf("want one group of copies, got %+v", found)
	}
	sample := found.Samples[0]
	if len(sample.Parts) != 2 {
		t.Fatalf("want both copies listed, got %+v", sample.Parts)
	}
	if sample.Library != "view-p" {
		t.Errorf("sample library %q, want the view id view-p", sample.Library)
	}
}
