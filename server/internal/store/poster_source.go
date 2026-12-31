package store

import (
	"database/sql"
	"errors"
	"path/filepath"
	"strings"
)

// Where a poster came from, as the app shows it: "Poster from AniList".
const (
	SourceTMDB       = "TMDB"
	SourceAniList    = "AniList"
	SourceIdentify   = "Identify"
	SourceChosen     = "chosen by hand"
	SourceFrame      = "a frame of the file"
	SourceEmbedded   = "the file itself"
	SourceShow       = "its show"
	SourceCollection = "its titles"
	SourceFiles      = "your files"
)

// MetaPosterPreference is which site's poster wins for a title matched on
// both: SourceTMDB (the default, and how it always was) or SourceAniList.
const MetaPosterPreference = "poster_preference"

// PosterSource names where a picture came from, from where it was saved and
// how it was tagged. Each writer keeps its own folder, so nothing new has to
// be recorded and every poster already on disk answers too.
func PosterSource(path, tag string) string {
	switch {
	case strings.HasPrefix(tag, "anilist"):
		return SourceAniList
	case strings.HasPrefix(tag, "mosaic"):
		return SourceCollection
	case strings.HasPrefix(tag, "inh-"):
		return SourceShow
	}
	switch filepath.Base(filepath.Dir(path)) {
	case "metadata", "episodes":
		return SourceTMDB
	case "anilist", "franchises", "seasons":
		return SourceAniList
	case "identified":
		return SourceIdentify
	case "chosen":
		return SourceChosen
	case "frames":
		return SourceFrame
	case "covers":
		return SourceEmbedded
	case "themes":
		return SourceCollection
	}
	return SourceFiles
}

// PosterWins says whether an automatic poster from incoming replaces the one
// there now. With TMDB preferred this is exactly the old behaviour: TMDB's
// poster always lands, AniList's only fills a gap. With AniList preferred,
// AniList's replaces TMDB's or a frame, and TMDB's no longer replaces it.
// Nothing automatic replaces a poster picked in Identify or by hand.
func PosterWins(current, incoming, prefer string) bool {
	if current == "" {
		return true
	}
	switch incoming {
	case SourceTMDB:
		return !(prefer == SourceAniList && current == SourceAniList)
	case SourceAniList:
		return prefer == SourceAniList && (current == SourceTMDB || current == SourceFrame)
	}
	return false
}

// HandPicked says whether a picture was chosen by a person, and so is never
// replaced by a change of match.
func HandPicked(source string) bool {
	return source == SourceIdentify || source == SourceChosen
}

// PosterPreference is the site whose poster wins; TMDB unless set.
func (s *Store) PosterPreference() (string, error) {
	v, err := s.Meta(MetaPosterPreference)
	if err != nil || v == SourceAniList {
		return v, err
	}
	return SourceTMDB, nil
}

// CurrentPosterSource is where an item's poster came from, "" for none.
func (s *Store) CurrentPosterSource(itemID string) string {
	return s.PictureSource(itemID, "Primary")
}

// PictureSource is where an item's picture of one kind came from, "" for none. One that can't
// be read counts as picked by hand, which nothing automatic replaces.
func (s *Store) PictureSource(itemID, kind string) string {
	var path, tag string
	err := s.DB.QueryRow(`SELECT path, tag FROM image WHERE item_id = ? AND kind = ? AND idx = 0`,
		itemID, kind).Scan(&path, &tag)
	if errors.Is(err, sql.ErrNoRows) {
		return ""
	}
	if err != nil {
		return SourceChosen
	}
	return PosterSource(path, tag)
}
