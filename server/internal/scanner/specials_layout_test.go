package scanner

import "testing"

// A special kept in the season folder it aired beside is season 0, not that
// season's episode 1.
func TestSpecialInSeasonFolder(t *testing.T) {
	got := Describe("/A", "/A/Paper Tower/Season 2/Paper Tower - Special 1 - Side Story One.mkv")
	if got.Kind != KindEpisode || got.Season != 0 || got.Episode != 1 || got.Series != "Paper Tower" {
		t.Fatalf("got %+v", got)
	}
	// A film whose folder holds an OVA-named file stays a film.
	if film := Describe("/M", "/M/Mech Film (1999)/Mech OVA 1.mkv"); film.Kind != KindMovie {
		t.Fatalf("film became %+v", film)
	}
}

// A named folder of OVAs keeps its own grouping.
func TestSpecialInNamedFolderStays(t *testing.T) {
	got := Describe("/A", "/A/Mech/OVA/Mech - Special 2 - Lost Episode.mkv")
	if got.Season == 0 && got.Episode == 2 {
		t.Fatalf("named folder folded into Specials: %+v", got)
	}
}
