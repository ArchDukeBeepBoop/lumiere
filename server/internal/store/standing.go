package store

import (
	"database/sql"
	"math"
	"strconv"
	"strings"
	"time"
)

// LookupAllowedClause leaves out libraries kept off the web. It reads `item`.
// See MetaLookupSkipped.
const LookupAllowedClause = `NOT EXISTS (
		SELECT 1 FROM library_folder lf, meta m
		WHERE m.key = 'metadata_skip_libraries' AND lf.folder_id = item.library_id
		  AND instr(',' || m.value || ',', ',' || lf.view_id || ',') > 0
	)`

// LookupAllowed is LookupAllowedClause for a query that calls the table something else.
func LookupAllowed(alias string) string {
	return strings.Replace(LookupAllowedClause, "item.library_id", alias+".library_id", 1)
}

// Standing is how one title is doing, in its source's own figures. They are
// only ever compared within a source. See Facts.
type Standing struct {
	Item, Source, Status, Language, Format string
	Trending, Month, Year, Overall         float64
	// Rating is the source's score out of ten, 0 where nobody has voted.
	Rating float64
}

// StandingTarget is a title that can be looked up, and where.
type StandingTarget struct {
	Item, Type, Tmdb string
	// AniList is the title's own entry first, then its seasons': a new season
	// is a separate entry there, and the one people are talking about.
	AniList []int
}

// StandingTargets lists the films and shows with an id to ask about, not read
// since: a pass that was cut short goes on where it stopped.
func (s *Store) StandingTargets(since time.Time) ([]StandingTarget, error) {
	rows, err := s.DB.Query(`
		SELECT item.id, item.type, COALESCE(a.value, ''),
		       COALESCE((SELECT group_concat(sa.value) FROM item se
		                 JOIN item_value sa ON sa.item_id = se.id AND sa.kind = 'season:anilist'
		                 WHERE se.series_id = item.id OR se.parent_id = item.id), ''),
		       COALESCE((SELECT value FROM item_value WHERE item_id = item.id AND kind = 'provider:Tmdb' LIMIT 1), '')
		FROM item
		LEFT JOIN item_value a ON a.item_id = item.id AND a.kind = 'provider:AniList'
		WHERE item.type IN ('Movie', 'Series') AND item.extra_type IS NULL AND `+LookupAllowedClause+`
		  AND NOT EXISTS (SELECT 1 FROM standing WHERE standing.item_id = item.id AND standing.read_at > ?
		                  AND standing.score IS NOT NULL)
		ORDER BY item.id`, since.UTC().Format(time.RFC3339))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []StandingTarget
	for rows.Next() {
		var t StandingTarget
		var own, seasons string
		if err := rows.Scan(&t.Item, &t.Type, &own, &seasons, &t.Tmdb); err != nil {
			return nil, err
		}
		if id, err := strconv.Atoi(own); err == nil && id > 0 {
			t.AniList = append(t.AniList, id)
			for _, v := range strings.Split(seasons, ",") {
				if n, err := strconv.Atoi(v); err == nil && n > 0 && n != id {
					t.AniList = append(t.AniList, n)
				}
			}
		}
		if len(t.AniList) > 0 || t.Tmdb != "" {
			out = append(out, t)
		}
	}
	return out, rows.Err()
}

// SaveStanding keeps one title's figures, and its rating where it has none:
// a rating already there, imported or typed, is left alone.
//
// TMDB gives today's popularity and no history, so a month and a year are
// running averages of the days read since: the first day they equal today.
func (s *Store) SaveStanding(v Standing, at time.Time) error {
	if v.Source == "tmdb" {
		var month, year float64
		err := s.DB.QueryRow(`SELECT month, year FROM standing WHERE item_id = ? AND source = 'tmdb'`, v.Item).Scan(&month, &year)
		switch err {
		case nil:
			v.Month = month + (v.Trending-month)/30
			v.Year = year + (v.Trending-year)/365
		case sql.ErrNoRows:
			v.Month, v.Year = v.Trending, v.Trending
		default:
			return err // the averages so far stay
		}
	}
	if _, err := s.DB.Exec(`
		INSERT INTO standing (item_id, source, trending, month, year, overall, status, language, format, read_at, score)
		VALUES (?,?,?,?,?,?,?,?,?,?,?)
		ON CONFLICT(item_id) DO UPDATE SET source = excluded.source, trending = excluded.trending,
			month = excluded.month, year = excluded.year, overall = excluded.overall, status = excluded.status,
			language = excluded.language, format = excluded.format, read_at = excluded.read_at, score = excluded.score`,
		v.Item, v.Source, v.Trending, v.Month, v.Year, v.Overall, v.Status, v.Language, v.Format,
		at.UTC().Format(time.RFC3339), v.Rating); err != nil {
		return err
	}
	return s.FillRating(v.Item, v.Rating)
}

// FillRating gives an unrated item a rating. Zero is nobody's vote, not a score.
func (s *Store) FillRating(item string, rating float64) error {
	if rating <= 0 {
		return nil
	}
	_, err := s.DB.Exec(`UPDATE item SET community_rating = ? WHERE id = ? AND COALESCE(community_rating, 0) <= 0`,
		math.Round(rating*10)/10, item)
	return err
}

// SettleRatings works out the ratings no site gives: a season's is its rated
// episodes' average, an unrated show's its seasons', a collection's its
// titles'. A collection follows its members; the others are only filled in.
func (s *Store) SettleRatings() error {
	for _, q := range []string{
		`UPDATE item SET community_rating = NULL WHERE community_rating <= 0`,
		`UPDATE item SET community_rating = r.average FROM (
			SELECT season_id AS id, ROUND(AVG(community_rating), 1) AS average FROM item
			WHERE type = 'Episode' AND extra_type IS NULL AND community_rating > 0 AND season_id IS NOT NULL
			GROUP BY season_id) r
		 WHERE item.id = r.id AND item.type = 'Season' AND item.community_rating IS NOT r.average`,
		`UPDATE item SET community_rating = r.average FROM (
			SELECT series_id AS id, ROUND(AVG(community_rating), 1) AS average FROM item
			WHERE type = 'Episode' AND extra_type IS NULL AND community_rating > 0 AND series_id IS NOT NULL
			GROUP BY series_id) r
		 WHERE item.id = r.id AND item.type = 'Series' AND item.community_rating IS NULL`,
		`UPDATE item SET community_rating = r.average FROM (
			SELECT l.parent_id AS id, ROUND(AVG(m.community_rating), 1) AS average
			FROM link l JOIN item m ON m.id = l.child_id
			WHERE m.community_rating > 0 GROUP BY l.parent_id) r
		 WHERE item.id = r.id AND item.type = 'BoxSet' AND item.community_rating IS NOT r.average`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			return err
		}
	}
	return nil
}
