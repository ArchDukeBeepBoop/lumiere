package metadata

import (
	"context"
	"strings"
	"time"

	"lumiere-server/internal/store"
)

// MetaAniListPosterRetry is set once every AniList-only title has been asked
// about on TMDB under AniList's names. See RetryAniListPosters.
const MetaAniListPosterRetry = "anilist_poster_retry"

// RetryTitles is what else to ask TMDB a title under, in order: the names
// AniList knows it by, without blanks, repeats or the name already tried.
func RetryTitles(name, original, romaji string) []string {
	seen := map[string]bool{strings.ToLower(strings.TrimSpace(name)): true}
	var out []string
	for _, t := range []string{romaji, original} {
		key := strings.ToLower(strings.TrimSpace(t))
		if key == "" || seen[key] {
			continue
		}
		seen[key] = true
		out = append(out, strings.TrimSpace(t))
	}
	return out
}

// RetryAniListPosters gives TMDB's poster to titles that wear AniList's
// because TMDB found nothing under the folder's name (2026-11-25: 242 shows,
// AniList's covers often the release art). Each is searched under
// AniList's names; only a confident match (Best) is used, and only the poster
// changes — nothing renamed, no TMDB id recorded, so a near miss costs one
// picture rather than spreading a wrong identity. Hand-picked posters are never
// touched (store.PosterWins). Returns posters replaced, titles asked, and
// whether every request was answered: a failed request is no answer, not a
// miss, and the caller asks again next time.
func (e *Enricher) RetryAniListPosters(ctx context.Context) (replaced, asked int, complete bool) {
	rows, err := e.Store.DB.Query(`
		SELECT item.id, item.type, item.name, COALESCE(item.original_title, ''),
		       COALESCE(item.production_year, 0), COALESCE(r.value, '')
		FROM item
		JOIN item_value a ON a.item_id = item.id AND a.kind = 'provider:AniList'
		LEFT JOIN item_value r ON r.item_id = item.id AND r.kind = 'title:romaji'
		WHERE item.type IN ('Series', 'Movie') AND ` + store.LookupAllowedClause + `
		  AND NOT EXISTS (SELECT 1 FROM item_value t WHERE t.item_id = item.id AND t.kind = 'provider:Tmdb')`)
	if err != nil {
		return 0, 0, false
	}
	type title struct {
		id, kind, name, original, romaji string
		year                             int
	}
	var titles []title
	for rows.Next() {
		var t title
		if rows.Scan(&t.id, &t.kind, &t.name, &t.original, &t.year, &t.romaji) == nil {
			titles = append(titles, t)
		}
	}
	rows.Close()
	if rows.Err() != nil {
		return 0, 0, false
	}

	complete = true
	prefer, err := e.Store.PosterPreference()
	if err != nil {
		return 0, 0, false
	}
	for _, t := range titles {
		if ctx.Err() != nil {
			return replaced, asked, false
		}
		if e.Store.CurrentPosterSource(t.id) != store.SourceAniList ||
			!store.PosterWins(store.SourceAniList, store.SourceTMDB, prefer) {
			continue
		}
		series := t.kind == "Series"
		for _, name := range RetryTitles(t.name, t.original, t.romaji) {
			asked++
			candidates, err := e.search(ctx, series, Pending{Name: name, Year: t.year})
			time.Sleep(250 * time.Millisecond)
			if err != nil {
				complete = false
				break
			}
			best, ok := Best(name, t.year, candidates)
			if !ok {
				continue
			}
			get := e.TMDB.Movie
			if series {
				get = e.TMDB.Series
			}
			details, err := get(ctx, best.ID)
			if err != nil {
				complete = false
				break
			}
			if details.PosterPath != "" && e.fetchImage(t.id, "Primary", "w780"+details.PosterPath) == nil {
				replaced++
			}
			break
		}
	}
	return replaced, asked, complete
}
