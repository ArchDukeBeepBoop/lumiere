package api

import (
	"context"
	"database/sql"

	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// HandPicked says whether a picture was chosen by a person, and so is never
// replaced by a change of match.
func HandPicked(source string) bool {
	return source == store.SourceIdentify || source == store.SourceChosen
}

// reArtShow, after a show is identified: its backdrop and its seasons' posters
// follow the new match (2026-11-29). Identify used to replace the show's poster
// alone, so a show moved from AniList's match to TMDB's kept the old site's
// backdrop and every season poster from the show it no longer was.
//
// The automatic pictures are cleared first, so a season the new match has no
// poster for shows the show's new one rather than the old show's. Hand-picked
// pictures stay. With a TMDB id and a key, TMDB's backdrop and season posters
// are fetched; with neither, the seasons fall back to the show's new poster.
func (h IdentifyHandler) reArtShow(ctx context.Context, showID, tmdbID string) {
	var kind string
	if h.Store.DB.QueryRow(`SELECT type FROM item WHERE id = ?`, showID).Scan(&kind) != nil || kind != "Series" {
		return
	}
	type season struct {
		id    string
		index sql.NullInt64
	}
	var seasons []season
	rows, err := h.Store.DB.Query(`SELECT id, index_number FROM item WHERE parent_id = ? AND type = 'Season'`, showID)
	if err != nil {
		return
	}
	for rows.Next() {
		var s season
		if rows.Scan(&s.id, &s.index) == nil {
			seasons = append(seasons, s)
		}
	}
	rows.Close()

	h.clearAutomatic(showID, "Backdrop")
	for _, s := range seasons {
		h.clearAutomatic(s.id, "Primary")
		// The old "nothing found" was about the old show.
		h.Store.DB.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = 'provider:none'`, s.id)
	}

	token := metadata.ReadToken(h.DataDir)
	if tmdbID == "" || token == "" {
		return
	}
	e := &metadata.Enricher{Store: h.Store, TMDB: metadata.NewTMDB(token), ImageDir: h.ImageDir, Log: h.Log}
	if details, err := e.TMDB.Series(ctx, tmdbID); err == nil && details.BackdropPath != "" &&
		!HandPicked(h.currentSource(showID, "Backdrop")) {
		if err := e.FetchImage(showID, "Backdrop", "w1280"+details.BackdropPath); err != nil {
			h.Log.Info("identify: backdrop not fetched", "item", showID, "error", err)
		}
	}
	for _, s := range seasons {
		if ctx.Err() != nil || HandPicked(h.Store.CurrentPosterSource(s.id)) || !s.index.Valid {
			continue
		}
		pending := metadata.PendingSeason{ID: s.id, Number: int(s.index.Int64), TmdbID: tmdbID}
		if _, err := e.EnrichSeason(ctx, pending); err != nil {
			h.Log.Info("identify: season poster not fetched", "item", s.id, "error", err)
		}
	}
}

// clearAutomatic removes an item's picture of one kind unless a person chose it.
func (h IdentifyHandler) clearAutomatic(itemID, kind string) {
	if HandPicked(h.currentSource(itemID, kind)) {
		return
	}
	h.Store.DB.Exec(`DELETE FROM image WHERE item_id = ? AND kind = ?`, itemID, kind)
}

func (h IdentifyHandler) currentSource(itemID, kind string) string {
	var path, tag string
	if h.Store.DB.QueryRow(`SELECT path, tag FROM image WHERE item_id = ? AND kind = ? AND idx = 0`,
		itemID, kind).Scan(&path, &tag) != nil {
		return ""
	}
	return store.PosterSource(path, tag)
}
