package store

import (
	"encoding/json"
	"sort"
	"time"
)

// The ranked special collections (2026-12-21).
const (
	// RuleBinge: shows to get through in a weekend or two — six to twenty-six
	// episodes, finished airing half a year ago, rated 7.5 or more; the best first.
	RuleBinge = "binge"
	// RuleOpenings: the anime whose openings the most people know, ranked by
	// AniList popularity among the formats that carry openings (TV, short TV,
	// web series). AnimeThemes, which knows the openings themselves, turns
	// automated clients away behind a challenge, so popularity stands in.
	RuleOpenings = "openings"
)

func (s *Store) ruleMembers(rule string) ([]string, bool) {
	switch rule {
	case RuleBinge:
		return s.idRead(`
			WITH e AS (SELECT series_id, COUNT(*) AS n, MAX(premiere_date) AS last FROM item
			           WHERE type = 'Episode' AND COALESCE(parent_index_number, 1) > 0
			             AND COALESCE(extra_type, '') = '' GROUP BY series_id)
			SELECT i.id FROM item i JOIN e ON e.series_id = i.id
			WHERE i.type = 'Series' AND e.n BETWEEN 6 AND 26 AND i.community_rating >= 7.5
			  AND (e.last IS NULL OR e.last < date('now', '-6 months'))
			ORDER BY i.community_rating DESC, e.n, i.sort_name`)
	case RuleOpenings:
		return s.openingsRanked()
	}
	return nil, false
}

// MetaLookupSkipped lists the libraries the naming pass leaves alone.
const MetaLookupSkipped = "metadata_skip_libraries"

const metaAniListPopularity = "anilist_popularity"

// Popularity is what AniList said of one entry.
type Popularity struct {
	Popularity int    `json:"p"`
	Format     string `json:"f"`
}

type popularityRecord struct {
	At      time.Time          `json:"at"`
	Entries map[int]Popularity `json:"entries"`
}

// SaveAniListPopularity keeps a whole fresh read. Only a complete read is
// saved, so a failed one leaves the last good ranking standing.
func (s *Store) SaveAniListPopularity(entries map[int]Popularity, at time.Time) error {
	data, err := json.Marshal(popularityRecord{At: at, Entries: entries})
	if err != nil {
		return err
	}
	return s.SetMeta(metaAniListPopularity, string(data))
}

// AniListPopularity is the last saved read and when it was made.
func (s *Store) AniListPopularity() (map[int]Popularity, time.Time) {
	raw, err := s.Meta(metaAniListPopularity)
	var rec popularityRecord
	if err != nil || raw == "" || json.Unmarshal([]byte(raw), &rec) != nil {
		return nil, time.Time{}
	}
	return rec.Entries, rec.At
}

var openingFormats = map[string]bool{"TV": true, "TV_SHORT": true, "ONA": true}

// openingsRanked orders the library's shows by their AniList entry's
// popularity, a show matched to several entries ranked by its best.
func (s *Store) openingsRanked() ([]string, bool) {
	pop, _ := s.AniListPopularity()
	if len(pop) == 0 {
		return nil, false // never read, or unreadable: not "none are popular"
	}
	matched, err := s.AniListMatched()
	if err != nil {
		return nil, false
	}
	best := map[string]int{}
	for id, items := range matched {
		p, ok := pop[id]
		if !ok || !openingFormats[p.Format] {
			continue
		}
		for _, item := range items {
			if p.Popularity > best[item] {
				best[item] = p.Popularity
			}
		}
	}
	shows, ok := s.idRead(`SELECT id FROM item WHERE type = 'Series'`)
	if !ok || len(best) == 0 {
		return nil, false
	}
	var ids []string
	for _, id := range shows {
		if best[id] > 0 {
			ids = append(ids, id)
		}
	}
	sort.SliceStable(ids, func(i, j int) bool { return best[ids[i]] > best[ids[j]] })
	return ids, true
}

// RankedTheme says whether a theme's collection is a ranking.
func RankedTheme(slug string) bool {
	for _, t := range DefaultThemes {
		if t.Slug == slug {
			return t.Rule != ""
		}
	}
	return false
}
