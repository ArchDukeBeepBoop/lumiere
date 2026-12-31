package metadata

import (
	"context"
	"errors"
	"time"

	"lumiere-server/internal/store"
)

// artAskedKind is when a title with a picture missing was last asked about.
const artAskedKind = "art:asked"

// askArtAgain is how long an answer of "none" stands. A new show's backdrop often comes later.
const askArtAgain = 30 * 24 * time.Hour

// PendingArt lists matched films and shows with no poster or no backdrop. Both came with the
// match and only then: a download that failed was never tried again. A frame of the file is a
// stand-in for a poster; one somebody asked for is kept elsewhere.
func (e *Enricher) PendingArt(limit int) ([]Pending, error) {
	rows, err := e.Store.DB.Query(`
		SELECT i.id, i.type, i.name, COALESCE(i.production_year, 0), min(v.value)
		FROM item i JOIN item_value v ON v.item_id = i.id AND v.kind = 'provider:Tmdb'
		WHERE i.type IN ('Movie', 'Series') AND `+store.LookupAllowed("i")+`
		  AND EXISTS (SELECT 1 FROM (SELECT 'Primary' AS kind UNION SELECT 'Backdrop') want
		    WHERE NOT EXISTS (SELECT 1 FROM image g WHERE g.item_id = i.id AND g.kind = want.kind AND g.path NOT LIKE '%/frames/%')
		      AND NOT EXISTS (SELECT 1 FROM item_value x WHERE x.item_id = i.id AND x.kind = 'art:removed' AND x.value = want.kind))
		  AND NOT EXISTS (SELECT 1 FROM item_value a WHERE a.item_id = i.id AND a.kind = '`+artAskedKind+`' AND a.value > ?)
		  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = i.id AND l.kind IN ('lock:images', 'lock:*'))
		GROUP BY i.id HAVING count(*) = 1
		ORDER BY i.date_created DESC LIMIT ?`,
		time.Now().Add(-askArtAgain).UTC().Format(time.RFC3339), limit)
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

// EnrichArt fetches the pictures a matched title is missing, and says whether it got one. It is
// asked about again soon only if something offered did not arrive.
func (e *Enricher) EnrichArt(ctx context.Context, item Pending) (bool, error) {
	ask := e.TMDB.Movie
	if item.Type == "Series" {
		ask = e.TMDB.Series
	}
	details, err := ask(ctx, item.TmdbID)
	if err != nil && !errors.Is(err, ErrNotFound) {
		return false, err
	}
	got := false
	if err == nil && matchFits(item, details) {
		for _, picture := range []struct{ kind, size, path string }{
			{"Primary", "w780", details.PosterPath}, {"Backdrop", "w1280", details.BackdropPath},
		} {
			has := e.Store.PictureSource(item.ID, picture.kind)
			if picture.path == "" || has != "" && has != store.SourceFrame {
				continue
			}
			if err := e.fetchImage(item.ID, picture.kind, picture.size+picture.path); err != nil {
				return got, err
			}
			got = true
		}
	}
	return got, e.Store.SetItemValue(item.ID, artAskedKind, time.Now().UTC().Format(time.RFC3339))
}
