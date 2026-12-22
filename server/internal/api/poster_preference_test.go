package api

import (
	"context"
	"io"
	"log/slog"
	"path/filepath"
	"testing"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// regression: the one-shot TMDB poster pass is marked done only when it ran.
// With no TMDB key it asks nothing, so it must try again at the next start
// rather than record that every AniList poster was looked at.
func TestPostersToTMDBOnceIsNotDoneWithoutAnAnswer(t *testing.T) {
	dir := t.TempDir()
	s, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	h := CollectionSuggestHandler{Store: s, DataDir: dir, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	h.PostersToTMDBOnce(context.Background())
	if done, _ := s.Meta(metadata.MetaAniListPosterRetry); done != "" {
		t.Fatalf("marked done with no key: %q", done)
	}
}

// With AniList preferred the pass must not run at all: it would undo the choice.
func TestPostersToTMDBOnceRespectsAniListPreference(t *testing.T) {
	dir := t.TempDir()
	s, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	s.SetMeta(store.MetaPosterPreference, store.SourceAniList)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('x', 'Series', 'X', 1)`)
	s.SetImage("x", "Primary", "/c/images/anilist/x-poster.jpg", "anilistab", 0)
	h := CollectionSuggestHandler{Store: s, DataDir: dir, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	h.PostersToTMDBOnce(context.Background())
	if got := s.CurrentPosterSource("x"); got != store.SourceAniList {
		t.Fatalf("poster changed to %q", got)
	}
}
