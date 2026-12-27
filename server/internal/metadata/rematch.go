package metadata

import (
	"context"
	"encoding/json"
	"errors"
	"strconv"

	"lumiere-server/internal/store"
)

// PendingRematch lists films and shows whose text is to be read again from their
// match. See store.MatchRefreshKind. One with two matches waits for Identify:
// either could be the wrong one.
func (e *Enricher) PendingRematch(limit int) ([]Pending, error) {
	rows, err := e.Store.DB.Query(`
		SELECT item.id, item.type, item.name, COALESCE(item.production_year, 0), v.value
		FROM item_value r
		JOIN item ON item.id = r.item_id AND item.type IN ('Movie', 'Series')
		JOIN item_value v ON v.item_id = item.id AND v.kind = 'provider:Tmdb'
		WHERE r.kind = '`+store.MatchRefreshKind+`' AND `+store.LookupAllowedClause+`
		  AND (SELECT count(*) FROM item_value c WHERE c.item_id = item.id AND c.kind = 'provider:Tmdb') = 1
		LIMIT ?`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []Pending
	for rows.Next() {
		var p Pending
		if err := rows.Scan(&p.ID, &p.Type, &p.Name, &p.Year, &p.TmdbID); err != nil {
			return nil, err
		}
		out = append(out, p)
	}
	return out, rows.Err()
}

// before is what a title said under its old match, kept beside it.
type before struct {
	Overview string   `json:"overview"`
	Rating   float64  `json:"rating"`
	Genres   []string `json:"genres"`
	Studios  []string `json:"studios"`
}

// Rematch gives a title its match's own description, rating, genres, studios,
// countries, tags and cast, in place of an earlier match's. True when it did.
//
// Everything is asked for before anything is replaced: with no answer the old
// text and the mark both stay, and the next pass asks again. A field the owner
// locked stays.
func (e *Enricher) Rematch(ctx context.Context, item Pending) (bool, error) {
	db := e.Store.DB
	var how string
	var old before
	if err := db.QueryRow(`SELECT r.value, COALESCE(i.overview, ''), COALESCE(i.community_rating, 0)
		FROM item_value r JOIN item i ON i.id = r.item_id WHERE r.item_id = ? AND r.kind = ?`,
		item.ID, store.MatchRefreshKind).Scan(&how, &old.Overview, &old.Rating); err != nil {
		return false, err
	}
	series := item.Type == "Series"
	ask := e.TMDB.Movie
	if series {
		ask = e.TMDB.Series
	}
	details, err := ask(ctx, item.TmdbID)
	if errors.Is(err, ErrNotFound) {
		return false, e.rematched(item.ID)
	}
	if err != nil {
		return false, err
	}
	// A film filed as a show has a film's id, which means something else here.
	sameYear := item.Year > 0 && details.Year > 0 && item.Year-details.Year <= 1 && details.Year-item.Year <= 1
	if !sameYear && !store.TitlesAgree(item.Name, details.Title) {
		return false, e.rematched(item.ID)
	}
	if how != store.MatchChanged && store.SameStory(old.Overview, details.Overview) {
		return false, e.rematched(item.ID)
	}
	credits, err := e.TMDB.Credits(ctx, series, item.TmdbID)
	if err != nil {
		return false, err
	}
	words, err := e.TMDB.Keywords(ctx, series, item.TmdbID)
	if err != nil {
		return false, err
	}

	locked := map[string]bool{}
	for _, field := range []string{"Overview", "Genres", "Studios", "Tags", "People"} {
		locked[field] = e.Store.IsLocked(item.ID, field)
	}
	old.Genres, old.Studios = e.values(item.ID, "genre"), e.values(item.ID, "studio")
	kept, err := json.Marshal(old)
	if err != nil {
		return false, err
	}

	tx, err := db.Begin()
	if err != nil {
		return false, err
	}
	defer tx.Rollback()
	exec := func(query string, args ...any) {
		if err == nil {
			_, err = tx.Exec(query, args...)
		}
	}
	replace := func(field, kind string, values []string) {
		if locked[field] {
			return
		}
		exec(`DELETE FROM item_value WHERE item_id = ? AND kind = ?`, item.ID, kind)
		for _, v := range values {
			exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, ?, ?) ON CONFLICT DO NOTHING`, item.ID, kind, v)
		}
	}
	exec(`DELETE FROM item_value WHERE item_id = ? AND kind = 'match:before'`, item.ID)
	exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'match:before', ?)`, item.ID, string(kept))
	if !locked["Overview"] {
		exec(`UPDATE item SET overview = ?, tagline = NULL WHERE id = ?`, nullString(details.Overview), item.ID)
	}
	exec(`UPDATE item SET community_rating = ?, official_rating = NULL, original_title = NULL,
		production_year = COALESCE(?, production_year) WHERE id = ?`, nullRating(details.Rating), nullYear(details.Year), item.ID)
	// The old match's date, unless it is this one's year.
	exec(`UPDATE item SET premiere_date = NULL WHERE id = ? AND substr(premiere_date, 1, 4) <> ?`, item.ID, strconv.Itoa(details.Year))
	replace("Genres", "genre", details.Genres)
	replace("Studios", "studio", details.Studios)
	replace("Tags", "tag", words)
	if !locked["People"] {
		exec(`DELETE FROM person WHERE item_id = ?`, item.ID)
		exec(`DELETE FROM item_value WHERE item_id = ? AND kind = 'credits:asked'`, item.ID)
	}
	exec(`DELETE FROM item_value WHERE item_id = ? AND kind = ?`, item.ID, store.MatchRefreshKind)
	if err != nil {
		return false, err
	}
	if err := writeCountries(tx, item.ID, details.Countries); err != nil {
		return false, err
	}
	if err := tx.Commit(); err != nil {
		return false, err
	}
	e.Log.Info("metadata: text follows the corrected match", "item", item.ID, "tmdb", item.TmdbID)
	if locked["People"] {
		return true, nil
	}
	_, err = e.fileCredits(item, credits)
	return true, err
}

// rematched drops the mark: asked, and nothing to change.
func (e *Enricher) rematched(itemID string) error {
	_, err := e.Store.DB.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = ?`, itemID, store.MatchRefreshKind)
	return err
}

func (e *Enricher) values(itemID, kind string) []string {
	rows, err := e.Store.DB.Query(`SELECT value FROM item_value WHERE item_id = ? AND kind = ? ORDER BY value`, itemID, kind)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out []string
	for rows.Next() {
		var v string
		if rows.Scan(&v) == nil {
			out = append(out, v)
		}
	}
	return out
}
