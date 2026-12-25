package store

import (
	"testing"
	"time"
)

func TestArtistsOfAPrivateLibraryAreNeverLookedUp(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('music', 'fm'), ('secret', 'fs')`,
		`INSERT INTO meta (key, value) VALUES ('private_libraries', 'secret')`,
		`INSERT INTO item (id, type, name, is_folder) VALUES ('open', 'MusicArtist', 'Open', 1), ('shut', 'MusicArtist', 'Shut', 1),
			('own', 'MusicArtist', 'Own', 1), ('off', 'MusicArtist', 'Off', 1)`,
		`INSERT INTO item (id, type, name, library_id, artists, is_folder) VALUES ('t1', 'Audio', '', 'fm', 'Open|Own|Off', 0),
			('t2', 'Audio', '', 'fs', 'Shut', 0)`,
		`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('own', 'Primary', 0, '/x', 'x')`,
		`INSERT INTO item_value (item_id, kind, value) VALUES ('off', 'art:removed', 'Primary')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	now := time.Now()
	list, err := s.ArtistsNeedingPhotos(10, now)
	if err != nil || len(list) != 1 || list[0].ID != "open" {
		t.Fatalf("got %v (%v), want only Open", list, err)
	}
	s.AskedForPhoto("open", "", now)
	if list, _ := s.ArtistsNeedingPhotos(10, now.Add(time.Hour)); len(list) != 0 {
		t.Errorf("asked again within the hour: %v", list)
	}
	if list, _ := s.ArtistsNeedingPhotos(10, now.Add(ArtistPhotoAgain+time.Hour)); len(list) != 1 {
		t.Error("never asked again")
	}
	if set, _ := s.SetFoundPhoto("own", "/y", "y"); set {
		t.Error("a found photo replaced one already there")
	}
}
