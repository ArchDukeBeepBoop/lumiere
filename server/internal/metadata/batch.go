package metadata

import (
	"database/sql"
	"fmt"
	"iter"
)

// scanBatches folds rows of (series name, TMDB id, season, episode, item id,
// group) into one batch per season of one show, in the order first seen. Keyed
// on the pair, because two shows can share a season number and a batch is only
// meaningful within one series.
func scanBatches(rows *sql.Rows) ([]SeasonBatch, error) {
	batches := map[string]*SeasonBatch{}
	var order []string
	for rows.Next() {
		var name, tmdbID, group string
		var season, episode int
		var id string
		if err := rows.Scan(&name, &tmdbID, &season, &episode, &id, &group); err != nil {
			return nil, err
		}
		key := tmdbID + "/" + group + "/" + fmt.Sprint(season)
		batch, seen := batches[key]
		if !seen {
			batch = &SeasonBatch{
				SeriesName: name, NamedBy: id, TmdbID: tmdbID, Season: season, Group: group,
				Episodes: map[int][]string{},
			}
			batches[key] = batch
			order = append(order, key)
		}
		batch.Episodes[episode] = append(batch.Episodes[episode], id)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	out := make([]SeasonBatch, 0, len(order))
	for _, key := range order {
		out = append(out, *batches[key])
	}
	return out, nil
}

// markAllMissed records the answer for every episode of a season TMDB does
// not have, so none of them is asked about again.
func (e *Enricher) markAllMissed(batch SeasonBatch) error {
	for _, itemID := range batch.each() {
		if err := e.markMissed(itemID); err != nil {
			return err
		}
	}
	return nil
}

// each yields every (episode number, item) in the batch — all the files that
// share a number, not one of them. Files share one where there are two cuts of
// an episode, or a title's own digit was read as the number; holding one id
// per number answered for one file a pass and left the rest for the next —
// 914 files here, each a two-minute pass of its own.
func (b SeasonBatch) each() iter.Seq2[int, string] {
	return func(yield func(int, string) bool) {
		for number, ids := range b.Episodes {
			for _, id := range ids {
				if !yield(number, id) {
					return
				}
			}
		}
	}
}
