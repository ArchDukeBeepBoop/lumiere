package api

import (
	"testing"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/store"
	"lumiere-server/internal/wikidata"
)

// roomsOf reads which libraries are private, from what the test stored.
func roomsOf(t *testing.T, s *store.Store) store.LibraryRooms {
	t.Helper()
	rooms, err := s.LibraryRooms()
	if err != nil {
		t.Fatal(err)
	}
	return rooms
}

// keepWomenIn runs the women creators pass over every matched title.
func keepWomenIn(t *testing.T, h CollectionSuggestHandler, c *anilist.Client, wd *wikidata.Client) (made, changed int) {
	t.Helper()
	matched, err := h.Store.AniListMatched()
	if err != nil {
		t.Fatal(err)
	}
	return h.womenCreators(t.Context(), c, wd, roomsOf(t, h.Store), matched)
}
