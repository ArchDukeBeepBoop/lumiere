package store

import "testing"

func TestPosterSourceNamesEverySavedKind(t *testing.T) {
	cases := map[[2]string]string{
		{"/c/images/metadata/x-primary.jpg", "ab12"}:    SourceTMDB,
		{"/c/images/anilist/x-poster.jpg", "anilistab"}: SourceAniList,
		{"/c/images/seasons/x.jpg", "ff"}:               SourceAniList,
		{"/c/images/identified/x.jpg", "ff"}:            SourceIdentify,
		{"/c/images/chosen/x.jpg", "ff"}:                SourceChosen,
		{"/c/images/frames/x.jpg", "ff"}:                SourceFrame,
		{"/c/images/covers/x.jpg", "ff"}:                SourceEmbedded,
		{"/c/images/franchises/x.jpg", "mosaicab"}:      SourceCollection,
		{"/media/Show/poster.jpg", "ff"}:                SourceFiles,
	}
	for in, want := range cases {
		if got := PosterSource(in[0], in[1]); got != want {
			t.Errorf("%v: got %q, want %q", in, got, want)
		}
	}
}

// regression: with TMDB preferred nothing changes from before the setting.
func TestPosterWinsKeepsTheOldRuleByDefault(t *testing.T) {
	if !PosterWins(SourceAniList, SourceTMDB, SourceTMDB) || PosterWins(SourceTMDB, SourceAniList, SourceTMDB) {
		t.Fatal("TMDB preferred: TMDB lands, AniList only fills a gap")
	}
	if !PosterWins("", SourceAniList, SourceTMDB) {
		t.Fatal("AniList fills an empty poster")
	}
}

// regression: preferring AniList keeps its poster against TMDB's.
func TestPosterWinsPrefersAniListWhenAsked(t *testing.T) {
	if !PosterWins(SourceTMDB, SourceAniList, SourceAniList) || PosterWins(SourceAniList, SourceTMDB, SourceAniList) {
		t.Fatal("AniList preferred: AniList replaces TMDB, and TMDB no longer replaces it")
	}
}

func TestPosterWinsNeverReplacesAHandPick(t *testing.T) {
	for _, pick := range []string{SourceIdentify, SourceChosen} {
		if PosterWins(pick, SourceAniList, SourceAniList) || PosterWins(pick, SourceAniList, SourceTMDB) {
			t.Fatalf("%s replaced by AniList", pick)
		}
	}
}

// regression: the preference reads TMDB unless AniList was chosen, so an
// unset or garbled value can never flip every poster to AniList's.
func TestPosterPreferenceDefaultsToTMDB(t *testing.T) {
	s := testStore(t)
	if from, _ := s.PosterPreference(); from != SourceTMDB {
		t.Fatal("unset must read TMDB")
	}
	s.SetMeta(MetaPosterPreference, "anilist")
	if from, _ := s.PosterPreference(); from != SourceTMDB {
		t.Fatal("only the exact value chooses AniList")
	}
	s.SetMeta(MetaPosterPreference, SourceAniList)
	if from, _ := s.PosterPreference(); from != SourceAniList {
		t.Fatal("AniList chosen")
	}
}
