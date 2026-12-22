package metadata

import (
	"reflect"
	"testing"
)

// regression: the 242 AniList-only shows were asked about on TMDB under the
// folder's name alone; AniList's names were never tried.
func TestRetryTitlesAsksUnderAniListsNames(t *testing.T) {
	got := RetryTitles("Folder Name", "Original", "Romaji Title")
	if !reflect.DeepEqual(got, []string{"Romaji Title", "Original"}) {
		t.Fatalf("got %v", got)
	}
}

func TestRetryTitlesNeverRepeatsOrAsksBlank(t *testing.T) {
	if got := RetryTitles("Same", " same ", ""); len(got) != 0 {
		t.Fatalf("got %v", got)
	}
	if got := RetryTitles("A", "B", "b"); !reflect.DeepEqual(got, []string{"b"}) {
		t.Fatalf("got %v", got)
	}
}
