package api

import (
	"errors"
	"fmt"
	"testing"

	"lumiere-server/internal/metadata"
)

// regression: one title TMDB lacks stopped the keyword backlog every night.
func TestKeywordBacklogMovesPastAMissingTitle(t *testing.T) {
	if mark, stop := keywordOutcome(fmt.Errorf("tmdb /3/movie/1/keywords: %w", metadata.ErrNotFound)); stop || !mark {
		t.Fatal("a missing title must be marked and passed")
	}
	if mark, stop := keywordOutcome(errors.New("network down")); !stop || mark {
		t.Fatal("an outage stops the pass and marks nothing")
	}
}
