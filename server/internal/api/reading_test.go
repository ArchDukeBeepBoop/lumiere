package api

import (
	"testing"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// Reads that must work for the test to mean anything.

func valueOf(t *testing.T, s *store.Store, id, kind string) string {
	t.Helper()
	v, err := s.ItemValue(id, kind)
	if err != nil {
		t.Fatal(err)
	}
	return v
}

func themeIn(t *testing.T, s *store.Store, slug string, private bool, rooms store.LibraryRooms) string {
	t.Helper()
	all, ok := s.AllThemeCollections()
	if !ok {
		t.Fatal("the theme collections could not be read")
	}
	for _, c := range all {
		if c.Slug == slug && rooms.In(c.Library, private) {
			return c.ID
		}
	}
	return ""
}

func marked(t *testing.T, s *store.Store, kind, value string) string {
	t.Helper()
	id, err := s.CollectionWithValue(kind, value)
	if err != nil {
		t.Fatal(err)
	}
	return id
}

func shelvesOf(t *testing.T, s *store.Store, id string) []store.Shelf {
	t.Helper()
	shelves, err := s.Shelves(id)
	if err != nil {
		t.Fatal(err)
	}
	return shelves
}

// picture is a small JPEG as far as its first bytes go.
func picture(t *testing.T, of string) metadata.Picture {
	t.Helper()
	p, err := metadata.PictureOf([]byte(aJPEG(of)))
	if err != nil {
		t.Fatal(err)
	}
	return p
}
