package store

import (
	"slices"
	"testing"
)

func TestPrivateLibraryNamesAreTheFolderViewAndPathNames(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('view-p', 'folder-p'), ('view-f', 'folder-f')`,
		`INSERT INTO item (id, type, name, is_folder, path) VALUES ('folder-p', 'CollectionFolder', 'Kept', 1, '/V/On Disk')`,
		`INSERT INTO item (id, type, name, is_folder) VALUES ('view-p', 'CollectionFolder', 'Room Shelf', 1)`,
		`INSERT INTO item (id, type, name, is_folder, path) VALUES ('folder-f', 'CollectionFolder', 'Films', 1, '/V/Films')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if err := s.SetMeta("private_libraries", "view-p"); err != nil {
		t.Fatal(err)
	}
	got, err := s.PrivateLibraryNames()
	if err != nil {
		t.Fatal(err)
	}
	for _, want := range []string{"Kept", "On Disk", "Room Shelf"} {
		if !slices.Contains(got, want) {
			t.Errorf("missing %q in %v", want, got)
		}
	}
	if slices.Contains(got, "Films") {
		t.Errorf("a regular library was listed: %v", got)
	}
}
