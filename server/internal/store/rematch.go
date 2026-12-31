package store

import "strings"

// A corrected match brings its own description.
//
// Identify replaced a title's ids, name and year, and the naming pass only fills
// what is empty, so the wrong match's description, studios and cast stayed for
// good: a science-fiction show kept the synopsis of the anime it shares a name
// with (2026-12-26). The new match is marked here and read by metadata.Rematch;
// the old text stays until TMDB has answered.

// MatchRefreshKind marks a film or show whose text is to be read again.
const MatchRefreshKind = "match:refresh"

const (
	// MatchChanged: identified as something else. All of the old text goes.
	MatchChanged = "changed"
	// MatchChecked: the text may be another title's. It goes only if TMDB's
	// description of this one is plainly about something else.
	MatchChecked = "check"
	// MatchAgain: the same match, asked for again by hand. What it is silent
	// about stays.
	MatchAgain = "again"
)

const metaMatchRefreshSeeded = "match_refresh_seeded"

// SeedMatchRefresh marks, once, the titles matched again before Identify did
// this: two sharing one description under different ids, those whose poster was
// picked in Identify, and those whose credits were fetched a second time.
func (s *Store) SeedMatchRefresh() (int, error) {
	if done, err := s.Meta(metaMatchRefreshSeeded); err != nil || done != "" {
		return 0, err
	}
	res, err := s.DB.Exec(`
		WITH matched AS (
			SELECT i.id, i.type, i.overview, v.value AS tmdb FROM item i
			JOIN item_value v ON v.item_id = i.id AND v.kind = 'provider:Tmdb'
			WHERE i.type IN ('Movie', 'Series') AND i.extra_type IS NULL AND COALESCE(i.overview, '') <> ''
		), shared AS (
			SELECT type, overview FROM matched GROUP BY type, overview HAVING count(DISTINCT tmdb) > 1
		)
		INSERT INTO item_value (item_id, kind, value)
		SELECT DISTINCT m.id, '` + MatchRefreshKind + `', '` + MatchChecked + `' FROM matched m
		WHERE EXISTS (SELECT 1 FROM shared WHERE shared.type = m.type AND shared.overview = m.overview)
		   OR EXISTS (SELECT 1 FROM image g WHERE g.item_id = m.id AND g.path LIKE '%/identified/%')
		   OR (SELECT count(*) FROM item_value c WHERE c.item_id = m.id AND c.kind = 'credits:asked') > 1
		ON CONFLICT DO NOTHING`)
	if err != nil {
		return 0, err
	}
	n, _ := res.RowsAffected()
	return int(n), s.SetMeta(metaMatchRefreshSeeded, "1")
}

// SameStory is whether two descriptions are of the same title: a quarter of the
// shorter one's longer words appear in the other. Two sites word one story
// differently but keep its names; two stories share next to nothing.
func SameStory(a, b string) bool {
	wa, wb := storyWords(a), storyWords(b)
	if len(wa) == 0 || len(wb) == 0 {
		return true // nothing to judge by
	}
	if len(wb) < len(wa) {
		wa, wb = wb, wa
	}
	shared := 0
	for w := range wa {
		if wb[w] {
			shared++
		}
	}
	return shared*4 >= len(wa)
}

func storyWords(text string) map[string]bool {
	words := map[string]bool{}
	for _, w := range titleWord.FindAllString(strings.ToLower(text), -1) {
		if len(w) > 4 && !commonStoryWords[w] {
			words[strings.TrimSuffix(w, "s")] = true
		}
	}
	return words
}

var commonStoryWords = map[string]bool{"about": true, "after": true, "against": true, "along": true, "before": true,
	"being": true, "between": true, "could": true, "every": true, "finds": true, "first": true, "their": true, "there": true,
	"these": true, "themselves": true, "through": true, "where": true, "which": true, "while": true, "without": true,
	"world": true, "would": true, "young": true, "other": true, "become": true, "becomes": true, "until": true}
