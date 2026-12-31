package store

import (
	"testing"
	"time"
)

// The storage page weighs a show by all its episodes, keeps each room to
// itself, and leaves out a library no view shows (2026-12-21).
func TestStatsWeighShowsByEpisodesRoomByRoom(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('vA', 'CollectionFolder', 'Anime', 1)`,
		`INSERT INTO item (id, type, name, is_folder) VALUES ('vP', 'CollectionFolder', 'Room', 1)`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('vA', 'fA'), ('vP', 'fP')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, community_rating) VALUES ('sh', 'Series', 'Show', 1, 'fA', 5.1)`,
		`INSERT INTO item (id, type, name, is_folder, library_id, series_id, size, runtime_ticks, path) VALUES ('e1', 'Episode', 'E1', 0, 'fA', 'sh', 1000, 36000000000, '/a/1')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, series_id, size, runtime_ticks, path) VALUES ('e2', 'Episode', 'E2', 0, 'fA', 'sh', 3000, 36000000000, '/a/2')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, size, path) VALUES ('m', 'Movie', 'Room Film', 0, 'fP', 9000, '/p/1')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, size, path) VALUES ('o', 'Movie', 'Orphan', 0, 'gone', 99999, '/o/1')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	s.SetMeta(MetaPrivateLibraries, "vP")
	rooms, err := s.LibraryRooms()
	if err != nil {
		t.Fatal(err)
	}
	main, err := s.StatTitles(false, rooms)
	if err != nil || len(main) != 1 || main[0].Bytes != 4000 || main[0].Files != 2 || main[0].Library != "Anime" {
		t.Fatalf("main room: %+v %v", main, err)
	}
	room, _ := s.StatTitles(true, rooms)
	if len(room) != 1 || room[0].ID != "m" {
		t.Fatalf("private room: %+v", room)
	}
}

func TestBuildStatsRanksWhatCouldGo(t *testing.T) {
	now := time.Date(2026, 12, 21, 0, 0, 0, 0, time.UTC)
	titles := []StatTitle{
		{ID: "big", Library: "Films", Bytes: 900, Files: 1, Played: 1, Hours: 2, Rating: 8, Added: "2026-11-01T00:00:00Z"},
		{ID: "old", Library: "Films", Bytes: 500, Files: 1, Hours: 1, Rating: 4, Added: "2024-01-01T00:00:00Z"},
		{ID: "dense", Library: "TV", Bytes: 400, Files: 10, Played: 3, Hours: 0.5, Rating: 6, Added: "2025-12-25T00:00:00Z"},
	}
	st := BuildStats(titles, now, 30)
	if st.Bytes != 1800 || st.Largest[0].ID != "big" || st.Libraries[0].Name != "Films" {
		t.Fatalf("totals: %+v", st)
	}
	if len(st.Watched) != 1 || st.Watched[0].ID != "big" {
		t.Fatalf("watched: %+v", st.Watched)
	}
	if len(st.NeverWatched) != 1 || st.NeverWatched[0].ID != "old" {
		t.Fatalf("never watched a year on: %+v", st.NeverWatched)
	}
	if st.Heaviest[0].ID != "dense" {
		t.Fatalf("per hour: %+v", st.Heaviest)
	}
	if len(st.LowestRated) != 3 || st.LowestRated[0].ID != "old" {
		t.Fatalf("lowest rated per library: %+v", st.LowestRated)
	}
}
