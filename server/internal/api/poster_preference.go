package api

import (
	"context"
	"encoding/json"
	"io"
	"net/http"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// PosterPreference is GET /Lumiere/Metadata/PosterPreference: {"Prefer": "TMDB"|"AniList"}.
func (h CollectionSuggestHandler) PosterPreference(w http.ResponseWriter, r *http.Request) {
	prefer, err := h.Store.PosterPreference()
	if unread(w, h.Log, err) {
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"Prefer": prefer})
}

// SetPosterPreference is POST /Lumiere/Metadata/PosterPreference {"Prefer": ...}:
// which site's poster wins for a title matched on both (store.PosterWins).
// Answered at once; the posters change in the background. Preferring AniList
// runs its pass, which now replaces TMDB's posters; going back to TMDB puts
// TMDB's poster back on every TMDB-matched title wearing AniList's.
func (h CollectionSuggestHandler) SetPosterPreference(w http.ResponseWriter, r *http.Request) {
	var body struct{ Prefer string }
	if err := json.NewDecoder(io.LimitReader(r.Body, 4<<10)).Decode(&body); err != nil ||
		(body.Prefer != store.SourceTMDB && body.Prefer != store.SourceAniList) {
		writeJSON(w, http.StatusBadRequest, errorBody{"Prefer is TMDB or AniList"})
		return
	}
	if h.Store.SetMeta(store.MetaPosterPreference, body.Prefer) != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not save"})
		return
	}
	h.Log.Info("posters: preference", "prefer", body.Prefer)
	background.Go("poster-preference", func() {
		ctx, cancel := context.WithTimeout(context.Background(), 60*time.Minute)
		defer cancel()
		if body.Prefer == store.SourceAniList {
			h.AniListFranchises(ctx, 4000)
			return
		}
		h.restoreTMDBPosters(ctx)
	})
	w.WriteHeader(http.StatusAccepted)
}

// restoreTMDBPosters gives each TMDB-matched title wearing AniList's poster
// TMDB's again, from its own TMDB entry: no new search, nothing renamed.
func (h CollectionSuggestHandler) restoreTMDBPosters(ctx context.Context) {
	token := metadata.ReadToken(h.DataDir)
	if token == "" {
		h.Log.Info("posters: no TMDB key, nothing restored")
		return
	}
	rows, err := h.Store.DB.Query(`
		SELECT item.id, item.type, v.value FROM item
		JOIN item_value v ON v.item_id = item.id AND v.kind = 'provider:Tmdb'
		WHERE item.type IN ('Series', 'Movie')`)
	if err != nil {
		h.Log.Error("posters: could not list", "error", err)
		return
	}
	type target struct{ id, kind, tmdb string }
	var targets []target
	for rows.Next() {
		var t target
		if rows.Scan(&t.id, &t.kind, &t.tmdb) == nil && h.Store.CurrentPosterSource(t.id) == store.SourceAniList {
			targets = append(targets, t)
		}
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		h.Log.Warn("posters: the list was cut short", "error", err)
	}
	tmdb := metadata.NewTMDB(token)
	e := &metadata.Enricher{Store: h.Store, TMDB: tmdb, ImageDir: h.imageDir(), Log: h.Log}
	restored := 0
	for _, t := range targets {
		if ctx.Err() != nil {
			break
		}
		get := tmdb.Series
		if t.kind == "Movie" {
			get = tmdb.Movie
		}
		details, err := get(ctx, t.tmdb)
		if err != nil || details.PosterPath == "" {
			continue
		}
		if e.FetchImage(t.id, "Primary", "w780"+details.PosterPath) == nil {
			restored++
		}
		time.Sleep(250 * time.Millisecond)
	}
	h.Log.Info("posters: TMDB restored", "titles", restored, "of", len(targets))
}

// PosterSources is GET /Lumiere/Metadata/PosterSources: {"Sources": {id: source}}
// for every poster, so the app can label the titles it cached before items
// carried LumierePosterSource. Asked once; the change feed keeps it current.
func (h CollectionSuggestHandler) PosterSources(w http.ResponseWriter, r *http.Request) {
	rows, err := h.Store.DB.Query(`SELECT item_id, path, tag FROM image WHERE kind = 'Primary' AND idx = 0`)
	if err != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read posters"})
		return
	}
	defer rows.Close()
	out := map[string]string{}
	for rows.Next() {
		var id, path, tag string
		if rows.Scan(&id, &path, &tag) == nil {
			out[id] = store.PosterSource(path, tag)
		}
	}
	if rows.Err() != nil {
		writeJSON(w, http.StatusInternalServerError, errorBody{"could not read posters"})
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"Sources": out})
}

// PostersToTMDBOnce, at start: with TMDB preferred, every title wearing
// AniList's poster gets TMDB's where TMDB has it — TMDB-matched titles from
// their own entry, AniList-only ones by asking TMDB under AniList's names
// (metadata.RetryAniListPosters). Marked done only when every request was
// answered, so an offline start asks again at the next.
func (h CollectionSuggestHandler) PostersToTMDBOnce(ctx context.Context) {
	if prefer, err := h.Store.PosterPreference(); err != nil || prefer != store.SourceTMDB {
		return
	}
	if done, err := h.Store.Meta(metadata.MetaAniListPosterRetry); err != nil || done != "" {
		return
	}
	token := metadata.ReadToken(h.DataDir)
	if token == "" {
		return
	}
	h.restoreTMDBPosters(ctx)
	e := &metadata.Enricher{Store: h.Store, TMDB: metadata.NewTMDB(token), ImageDir: h.imageDir(), Log: h.Log}
	replaced, asked, complete := e.RetryAniListPosters(ctx)
	h.Log.Info("posters: AniList-only titles", "tmdb posters", replaced, "asked", asked, "complete", complete)
	if complete {
		h.Store.SetMeta(metadata.MetaAniListPosterRetry, time.Now().UTC().Format(time.RFC3339))
	}
}
