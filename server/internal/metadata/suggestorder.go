package metadata

import (
	"context"
	"errors"
	"fmt"
	"sort"
	"strings"
	"time"

	"lumiere-server/internal/store"
)

// Suggesting an episode order for every show that needs one.
//
// Episode Order… marks the order that fits a show's folders, but only when
// someone opens it for that show — and the shows that need it are exactly
// the ones nobody knows to open: their episodes quietly wear filename titles,
// or the titles in their files' tags with nothing from TMDB beside them.
// A few are checked each naming pass, and a clear fit is written down for
// Library Health to offer.

const suggestedGroupKind = "tmdb:suggestedgroup"

// SuggestOrders checks up to `limit` shows TMDB cannot name three episodes of
// and with no order chosen or suggested yet, and records the order that fits
// their folders, where one fits every season. Returns how many were suggested.
//
// A show is asked about again when its seasons change. The check used to be
// once for good, so a show checked while its folders fit nothing — As a
// Reincarnated Aristocrat on 25 October, five of Season 2's episodes then
// filed in Season 1, Season 3 not yet begun — was never checked again after
// they did. And it counted only filename titles, which that show had none of:
// its files carry their titles in their tags.
func (e *Enricher) SuggestOrders(ctx context.Context, limit int) int {
	rows, err := e.Store.DB.Query(`
		SELECT s.id, v.value,
		       COALESCE((SELECT c.value FROM item_value c WHERE c.item_id = s.id AND c.kind = 'suggestion:checked' LIMIT 1), '')
		FROM item s
		JOIN item_value v ON v.item_id = s.id AND v.kind = 'provider:Tmdb'
		WHERE s.type = 'Series' AND ` + store.LookupAllowed("s") + `
		  AND NOT EXISTS (SELECT 1 FROM item_value g WHERE g.item_id = s.id
		                  AND g.kind IN ('` + episodeGroupKind + `', '` + suggestedGroupKind + `'))
		  AND (SELECT count(*) FROM item ep WHERE ep.series_id = s.id AND ep.type = 'Episode'
		       AND (` + filenameNameClause("ep") + `
		            OR EXISTS (SELECT 1 FROM item_value n WHERE n.item_id = ep.id AND n.kind = 'provider:none'))) >= 3`)
	if err != nil {
		return 0
	}
	type show struct{ id, tmdb, checked string }
	var candidates []show
	for rows.Next() {
		var s show
		if rows.Scan(&s.id, &s.tmdb, &s.checked) == nil {
			candidates = append(candidates, s)
		}
	}
	rows.Close()
	if rows.Err() != nil {
		return 0
	}
	var shows []show
	sizes, shapes := map[string]map[int]int{}, map[string]string{}
	for _, s := range candidates {
		if len(shows) >= limit {
			break
		}
		seasons, err := e.LocalSeasonSizes(s.id)
		if err != nil {
			return 0
		}
		shape := SeasonShape(seasons)
		if _, last, _ := strings.Cut(s.checked, "\t"); s.checked != "" && last == shape {
			continue // asked about with these seasons already
		}
		sizes[s.id], shapes[s.id] = seasons, shape
		shows = append(shows, s)
	}

	suggested := 0
	for _, s := range shows {
		order, err := e.orderFitting(ctx, s.tmdb, sizes[s.id])
		if err != nil {
			// No answer: asked again next pass. Marked before asking, a show checked
			// while the network was down was never asked about again.
			break
		}
		if order != "" {
			if e.Store.SetItemValue(s.id, suggestedGroupKind, order) != nil {
				break
			}
			suggested++
		}
		// Checked, with the seasons it was checked with, so a show with no fitting
		// order is not asked about again until they change.
		e.Store.SetItemValue(s.id, "suggestion:checked", time.Now().UTC().Format(time.RFC3339)+"\t"+shapes[s.id])
		time.Sleep(250 * time.Millisecond)
	}
	return suggested
}

// orderFitting is the first of a show's other orders that fits its folders, as it is
// recorded, or "". An error means TMDB did not answer.
func (e *Enricher) orderFitting(ctx context.Context, tmdb string, local map[int]int) (string, error) {
	groups, err := e.TMDB.EpisodeGroups(ctx, tmdb)
	if err != nil && !errors.Is(err, ErrNotFound) {
		return "", err
	}
	for i, g := range groups {
		if i >= 6 {
			break
		}
		sizes, err := e.TMDB.PartSizes(ctx, g.ID)
		if errors.Is(err, ErrNotFound) {
			continue
		}
		if err != nil {
			return "", err
		}
		if Fit(local, sizes) >= 1 {
			return fmt.Sprintf("%s\t%s", g.ID, g.Name), nil
		}
	}
	return "", nil
}

// SeasonShape is a show's episodes per season as one comparable string,
// `1:12,2:12,3:8`. Pure.
func SeasonShape(sizes map[int]int) string {
	seasons := make([]int, 0, len(sizes))
	for season := range sizes {
		seasons = append(seasons, season)
	}
	sort.Ints(seasons)
	parts := make([]string, len(seasons))
	for i, season := range seasons {
		parts[i] = fmt.Sprintf("%d:%d", season, sizes[season])
	}
	return strings.Join(parts, ",")
}
