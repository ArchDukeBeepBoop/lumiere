package metadata

import (
	"context"
	"errors"
	"fmt"
	"time"

	"lumiere-server/internal/store"
)

// ratingAskedKind marks an episode whose rating was asked for, and when: one
// nobody had voted on is asked about again later, not every night.
const ratingAskedKind = "rating:asked"

// RatingRecheck is how long an unrated episode waits before it is asked again.
const RatingRecheck = 60 * 24 * time.Hour

// PendingEpisodeRatings lists seasons holding episodes with no rating.
func (e *Enricher) PendingEpisodeRatings(now time.Time) ([]SeasonBatch, error) {
	rows, err := e.Store.DB.Query(`
		SELECT parent.name, COALESCE(own.value, v.value),
		       COALESCE(own_n.value, item.parent_index_number),
		       item.index_number, item.id, COALESCE(g.value, '')
		FROM item
		JOIN item parent ON parent.id = item.series_id AND parent.type = 'Series'
		LEFT JOIN item_value v ON v.item_id = parent.id AND v.kind = 'provider:Tmdb'
		LEFT JOIN item_value g ON g.item_id = parent.id AND g.kind = '`+episodeGroupKind+`'
		LEFT JOIN item_value own ON own.item_id = item.parent_id AND own.kind = 'provider:Tmdb'
		LEFT JOIN item_value own_n ON own_n.item_id = item.parent_id AND own_n.kind = 'provider:TmdbSeason'
		WHERE item.type = 'Episode' AND item.extra_type IS NULL
		  AND COALESCE(item.community_rating, 0) <= 0
		  AND COALESCE(own.value, v.value) IS NOT NULL
		  AND COALESCE(own_n.value, item.parent_index_number) IS NOT NULL
		  AND item.index_number IS NOT NULL
		  AND NOT EXISTS (SELECT 1 FROM item_value a WHERE a.item_id = item.id
		                  AND a.kind = '`+ratingAskedKind+`' AND a.value > ?)
		  AND `+store.LookupAllowedClause+`
		ORDER BY item.date_created DESC`, now.Add(-RatingRecheck).UTC().Format(time.RFC3339))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanBatches(rows)
}

// RateEpisodes asks for one season and rates the episodes in it. An answer
// marks them asked, a season TMDB does not have included; no answer does not.
func (e *Enricher) RateEpisodes(ctx context.Context, batch SeasonBatch, now time.Time) error {
	facts, err := e.seasonFacts(ctx, batch)
	if err != nil && !errors.Is(err, ErrNotFound) {
		return err
	}
	for number, itemID := range batch.each() {
		if f, found := facts[number]; found && f.Rating > 0 {
			// Not another episode's rating, where TMDB counts seasons
			// differently from the folders. See nameEpisode.
			own, others := e.fileTitles(itemID)
			if store.JudgeProviderTitle(f.Name, own, others) != store.TitleShifted {
				if err := e.Store.FillRating(itemID, f.Rating); err != nil {
					return err
				}
			}
		}
		if _, err := e.Store.DB.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = ?`, itemID, ratingAskedKind); err != nil {
			return err
		}
		if _, err := e.Store.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, ?, ?)`,
			itemID, ratingAskedKind, now.UTC().Format(time.RFC3339)); err != nil {
			return err
		}
	}
	return nil
}

// TitleStanding is how a film or show is doing on TMDB today.
type TitleStanding struct {
	Popularity float64 `json:"popularity"`
	Rating     float64 `json:"vote_average"`
	Votes      int     `json:"vote_count"`
	Status     string  `json:"status"`
	Language   string  `json:"original_language"`
}

// Standing reads one title's figures.
func (t *TMDB) Standing(ctx context.Context, series bool, id string) (TitleStanding, error) {
	kind := "movie"
	if series {
		kind = "tv"
	}
	var out TitleStanding
	return out, t.get(ctx, fmt.Sprintf("/3/%s/%s", kind, id), nil, &out)
}
