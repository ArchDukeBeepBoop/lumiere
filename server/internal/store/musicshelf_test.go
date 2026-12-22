package store

import (
	"math/rand/v2"
	"reflect"
	"strings"
	"testing"
)

// The bug on screen: every artist opened to an empty page. No artist row has
// children, and a guest was matched only when the whole tag was their name.
func TestRegressionAGuestsPageHasTheTracksAndAlbumsTheyAreOn(t *testing.T) {
	s := testStore(t)
	if _, err := s.DB.Exec(`INSERT INTO item (id, type, name, is_folder, parent_id, album_artist, artists) VALUES
		('lw', 'MusicArtist', 'Lil Wayne', 1, NULL, NULL, NULL),
		('dk', 'MusicArtist', 'DJ Khaled', 1, NULL, NULL, NULL),
		('dkf', 'MusicArtist', 'DJ Khaled feat. Rick Ross, Lil Wayne & T-Pain', 1, NULL, NULL, NULL),
		('al', 'MusicAlbum', 'We the Best', 1, 'music', 'DJ Khaled', NULL),
		('t1', 'Audio', 'Welcome', 0, 'al', 'DJ Khaled', 'DJ Khaled feat. Rick Ross, Lil Wayne & T-Pain'),
		('t2', 'Audio', 'Alone', 0, 'al', 'DJ Khaled', 'DJ Khaled')`); err != nil {
		t.Fatal(err)
	}
	for _, c := range []struct{ artist, kind, want string }{
		{"lw", "Audio", "t1"}, {"lw", "MusicAlbum", "al"}, {"dk", "Audio", "t1 t2"}, {"dk", "MusicAlbum", "al"},
	} {
		got, _, err := s.Items(Query{Types: []string{c.kind}, Recursive: true, ArtistIDs: []string{c.artist}})
		if err != nil {
			t.Fatal(err)
		}
		found := map[string]bool{}
		for _, it := range got {
			found[it.ID] = true
		}
		for _, id := range strings.Fields(c.want) {
			if !found[id] {
				t.Errorf("%s's %s: %q is missing from %v", c.artist, c.kind, id, found)
			}
		}
		if len(found) != len(strings.Fields(c.want)) {
			t.Errorf("%s's %s: got %v, want %s", c.artist, c.kind, found, c.want)
		}
	}
	artists, _, _ := s.Items(Query{Types: []string{"MusicArtist"}, Recursive: true, OneArtistPerName: true})
	if len(artists) != 2 {
		t.Errorf("a feat. credit is not an artist: got %d rows, want 2", len(artists))
	}
}

func TestRegressionTopArtistsDoNotCountPartOfANameOrAFeatCredit(t *testing.T) {
	artists := map[string]artistRow{
		"hole": {"h", "Hole"}, "saint jhn": {"s", "SAINt JHN"},
		"saint jhn feat. a boogie": {"sf", "SAINt JHN feat. A Boogie"},
	}
	tracks := []creditedTrack{
		{artists: "Black Hole Sun Band", plays: 9}, {artists: "SAINt JHN feat. A Boogie", plays: 2}, {artists: "Hole"},
	}
	if got := rankArtists(tracks, artists, 10); !reflect.DeepEqual(got, []string{"s", "h"}) {
		t.Errorf("got %v", got)
	}
}

func TestMusicShelves(t *testing.T) {
	albums := []shelfAlbum{
		{id: "big", name: "Big", artist: "Gorillaz", added: "2026-01-01", cover: true},
		{id: "played", name: "Played", artist: "Hole", added: "2026-03-01", cover: true},
		{id: "mix", name: "Mix", artist: "Various Artists", added: "2026-02-01"},
		{id: "empty", name: "Empty", artist: "Nobody", added: "2026-09-01", cover: true},
	}
	tracks := []shelfTrack{
		{id: "1", album: "big"}, {id: "2", album: "big"}, {id: "3", album: "played", plays: 1, lastPlayed: "2026-12-01"},
		{id: "4", album: "mix"}, {id: "5", album: "mix"}, {id: "6", album: "mix"}, {id: "7", album: "big", lastPlayed: "2026-12-09"},
	}
	for kind, want := range map[string][]string{
		"topalbums": {"played", "big"}, "played": {"played"}, "added": {"played", "mix", "big"}, "rediscover": {"big"},
	} {
		got, err := shelveAlbums(append([]shelfAlbum{}, albums...), tracks, kind, "2026-12-22", 10)
		if err != nil || !reflect.DeepEqual(got, want) {
			t.Errorf("%s: got %v (%v), want %v", kind, got, err, want)
		}
	}
	if got := topSongs(tracks, 10); !reflect.DeepEqual(got, []string{"3"}) {
		t.Errorf("only songs played make a chart: %v", got)
	}
	if _, err := shelveAlbums(nil, nil, "nonsense", "", 10); err == nil {
		t.Error("an unknown shelf is an error, not an empty row")
	}
}

func TestRadioGoesWithItsSeedAndSpreadsItsArtists(t *testing.T) {
	var tracks []radioTrack
	for i := 0; i < 6; i++ {
		n := string(rune('a' + i))
		tracks = append(tracks,
			radioTrack{id: "lp" + n, name: n, artist: "linkin park", genres: []string{"nu metal", "rock"}, year: 2000},
			radioTrack{id: "ev" + n, name: n, artist: "evanescence", genres: []string{"nu metal"}, year: 2003},
			radioTrack{id: "so" + n, name: n, artist: "system of a down", genres: []string{"nu metal"}, year: 2001, plays: 1},
			radioTrack{id: "rh" + n, name: n, artist: "rihanna", genres: []string{"pop"}, year: 2012})
	}
	rnd := rand.New(rand.NewPCG(1, 2))
	got := pickRadio(tracks, RadioSeed{ID: "lpa"}, map[string]bool{"lpa": true}, []string{"eva"}, 12, rnd)
	if len(got) != 12 {
		t.Fatalf("got %d tracks", len(got))
	}
	for i, id := range got {
		if strings.HasPrefix(id, "rh") || id == "lpa" || id == "eva" {
			t.Errorf("%s has no place on this station", id)
		}
		if i > 0 && id[:2] == got[i-1][:2] {
			t.Errorf("%s straight after %s: the same artist twice running", id, got[i-1])
		}
	}
	if got := pickRadio(tracks, RadioSeed{Genre: "Pop"}, nil, nil, 50, rnd); len(got) != 6 {
		t.Errorf("a genre station is that genre: %v", got)
	}
	if got := pickRadio(tracks, RadioSeed{Decade: 2010}, nil, nil, 50, rnd); len(got) != 6 {
		t.Errorf("a decade station is that decade: %v", got)
	}
	if got := pickRadio(tracks, RadioSeed{Station: "unplayed"}, nil, nil, 50, rnd); len(got) != 18 {
		t.Errorf("unplayed: got %d, want 18", len(got))
	}
	if got := pickRadio(tracks, RadioSeed{ID: "gone"}, nil, nil, 50, rnd); got != nil {
		t.Errorf("a seed that isn't here is no station, not the whole library: %v", got)
	}
	twice := []radioTrack{{id: "single", name: "In the End", artist: "lp", year: 2001}, {id: "album", name: "In The End", artist: "lp", year: 2000}}
	if got := pickRadio(twice, RadioSeed{Decade: 2000}, nil, nil, 50, rnd); len(got) != 1 {
		t.Errorf("the single and the album track are one song: %v", got)
	}
}
