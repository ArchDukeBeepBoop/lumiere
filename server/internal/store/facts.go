package store

import (
	"math"
	"sort"
	"strings"
)

// TitleFacts is what a library is filtered and ordered by that a title's own
// row does not carry. Orders are places from 0 to 1000, the higher the better,
// and 0 is unknown.
type TitleFacts struct {
	Format    string   `json:"f,omitempty"`
	Status    string   `json:"s,omitempty"`
	Language  string   `json:"l,omitempty"`
	Quality   string   `json:"q,omitempty"`
	HDR       bool     `json:"h,omitempty"`
	Audio     []string `json:"a,omitempty"`
	Subtitles []string `json:"u,omitempty"`
	Tags      []int    `json:"t,omitempty"`
	Trending  int      `json:"tr,omitempty"`
	Month     int      `json:"mo,omitempty"`
	Year      int      `json:"ye,omitempty"`
	Overall   int      `json:"al,omitempty"`
	Best      int      `json:"be,omitempty"`
}

// Facts is every film's, show's and loose video's, with the tag names once.
type Facts struct {
	Tags  []string               `json:"tags"`
	Items map[string]*TitleFacts `json:"items"`
}

// Facts reads the lot. A read that fails is an error, never a shorter answer.
func (s *Store) Facts() (Facts, error) {
	out := Facts{Tags: []string{}, Items: map[string]*TitleFacts{}}
	var ranked []rankedTitle
	err := s.eachRow(`SELECT i.id, i.type, COALESCE(i.community_rating, 0), COALESCE(s.source, ''),
			COALESCE(s.trending, 0), COALESCE(s.month, 0), COALESCE(s.year, 0), COALESCE(s.overall, 0),
			COALESCE(s.status, ''), COALESCE(s.language, ''), COALESCE(s.format, ''), COALESCE(s.score, 0)
		FROM item i LEFT JOIN standing s ON s.item_id = i.id
		WHERE i.type IN ('Movie', 'Series', 'Video') AND i.extra_type IS NULL`, func(scan func(...any) error) error {
		var r rankedTitle
		var kind, status, format string
		f := &TitleFacts{}
		if err := scan(&r.id, &kind, &r.rating, &r.source, &r.trending, &r.month, &r.year, &r.overall,
			&status, &f.Language, &format, &r.score); err != nil {
			return err
		}
		f.Status, f.Format = plainStatus(status), plainFormat(kind, format)
		out.Items[r.id] = f
		ranked = append(ranked, r)
		return nil
	})
	if err != nil {
		return out, err
	}
	rank(ranked, out.Items)

	number := map[string]int{}
	err = s.eachRow(`SELECT item_id, value FROM item_value WHERE kind = 'tag' ORDER BY item_id, value`, func(scan func(...any) error) error {
		var id, tag string
		if err := scan(&id, &tag); err != nil {
			return err
		}
		f := out.Items[id]
		if tag = strings.TrimSpace(tag); f == nil || tag == "" {
			return nil
		}
		n, seen := number[strings.ToLower(tag)]
		if !seen {
			n = len(out.Tags)
			number[strings.ToLower(tag)] = n
			out.Tags = append(out.Tags, tag)
		}
		f.Tags = append(f.Tags, n)
		return nil
	})
	if err != nil {
		return out, err
	}
	return out, s.streamFacts(out.Items)
}

// streamFacts reads each title's languages and picture. A show has a language
// when at least half its episodes do: one dubbed special is not a dub.
//
// Counted here, not by SQLite: joining and grouping a quarter of a million
// streams took it a minute (2026-12-24).
func (s *Store) streamFacts(items map[string]*TitleFacts) error {
	type tally struct {
		files, hdr              int
		pictures, audio, titles map[string]int
	}
	titles := map[string]*tally{}
	owner := map[string]*tally{}
	err := s.eachRow(`SELECT id, COALESCE(series_id, id) FROM item
		WHERE type IN ('Movie', 'Episode', 'Video') AND extra_type IS NULL`, func(scan func(...any) error) error {
		var id, title string
		if err := scan(&id, &title); err != nil {
			return err
		}
		if items[title] == nil {
			return nil
		}
		if titles[title] == nil {
			titles[title] = &tally{pictures: map[string]int{}, audio: map[string]int{}, titles: map[string]int{}}
		}
		owner[id] = titles[title]
		return nil
	})
	if err != nil {
		return err
	}
	// One file with two English tracks is one file in English.
	seen := map[[3]string]bool{}
	err = s.eachRow(`SELECT item_id, type, COALESCE(language, ''), COALESCE(width, 0), COALESCE(height, 0),
			COALESCE(video_range_type, '') FROM stream`, func(scan func(...any) error) error {
		var id, kind, language, light string
		var width, height int
		if err := scan(&id, &kind, &language, &width, &height, &light); err != nil {
			return err
		}
		t := owner[id]
		if t == nil {
			return nil
		}
		code := ""
		if kind != "Video" {
			if code = plainLanguage(language); code == "" {
				return nil
			}
		}
		if key := [3]string{id, kind, code}; seen[key] {
			return nil
		} else {
			seen[key] = true
		}
		switch kind {
		case "Video":
			t.files++
			t.pictures[quality(width, height)]++
			if light != "" && light != "SDR" {
				t.hdr++
			}
		case "Audio":
			t.audio[code]++
		case "Subtitle":
			t.titles[code]++
		}
		return nil
	})
	if err != nil {
		return err
	}
	for id, t := range titles {
		f := items[id]
		for _, q := range []string{"4K", "1080p", "720p", "SD"} { // the commonest; the better on a tie
			if t.pictures[q] > 0 && (f.Quality == "" || t.pictures[q] > t.pictures[f.Quality]) {
				f.Quality = q
			}
		}
		f.HDR = t.hdr > 0 && t.hdr*2 >= t.files
		f.Audio = mostly(t.audio, t.files)
		f.Subtitles = mostly(t.titles, t.files)
	}
	return nil
}

func mostly(held map[string]int, files int) []string {
	var out []string
	for code, n := range held {
		if n*2 >= files {
			out = append(out, code)
		}
	}
	sort.Strings(out)
	return out
}

func (s *Store) eachRow(query string, take func(scan func(...any) error) error) error {
	rows, err := s.DB.Query(query)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		if err := take(rows.Scan); err != nil {
			return err
		}
	}
	return rows.Err()
}

type rankedTitle struct {
	id, source                             string
	rating, trending, month, year, overall float64
	score                                  float64 // the source's own, 0 for none
}

// rank places every title among those from its own source, so AniList's counts
// and TMDB's, which are not the same kind of number, can share one order.
func rank(titles []rankedTitle, items map[string]*TitleFacts) {
	bySource := map[string][]rankedTitle{}
	for _, t := range titles {
		bySource[t.source] = append(bySource[t.source], t)
	}
	for source, list := range bySource {
		if source != "" {
			place(list, func(t rankedTitle) float64 { return t.trending }, func(id string, n int) { items[id].Trending = n })
			place(list, func(t rankedTitle) float64 { return t.month }, func(id string, n int) { items[id].Month = n })
			place(list, func(t rankedTitle) float64 { return t.year }, func(id string, n int) { items[id].Year = n })
			place(list, func(t rankedTitle) float64 { return t.overall }, func(id string, n int) { items[id].Overall = n })
		}
		best(list, items)
	}
}

func place(list []rankedTitle, value func(rankedTitle) float64, set func(string, int)) {
	sorted := append([]rankedTitle(nil), list...)
	sort.SliceStable(sorted, func(i, j int) bool { return value(sorted[i]) < value(sorted[j]) })
	for i, at := 0, 0; i < len(sorted); i++ {
		if value(sorted[i]) <= 0 {
			continue // unknown, not last
		}
		if i == 0 || value(sorted[i]) != value(sorted[at]) {
			at = i
		}
		set(sorted[i].id, max(1, (at+1)*1000/len(sorted)))
	}
}

// best is the rating pulled towards the average until enough people have
// voted: a 10 from three of them does not outrank an 8.7 from half a million.
// Only a source's own score is weighed by its audience: a 10 from three people
// on one site is not what seventy thousand on another think. In hundredths.
func best(list []rankedTitle, items map[string]*TitleFacts) {
	var sum float64
	var rated int
	var votes []float64
	for _, t := range list {
		if t.rating > 0 {
			sum += t.rating
			rated++
			if t.score > 0 {
				votes = append(votes, t.overall)
			}
		}
	}
	if rated == 0 {
		return
	}
	average := sum / float64(rated)
	enough := 100.0
	if len(votes) > 0 {
		sort.Float64s(votes)
		enough = max(enough, votes[len(votes)/4])
	}
	for _, t := range list {
		if t.rating <= 0 {
			continue
		}
		votes, rating := t.overall, t.score
		if rating <= 0 || votes <= 0 {
			votes, rating = enough/4, t.rating // by an unknown number: a fifth of its word
		}
		items[t.id].Best = int(math.Round(100 * (votes*rating + enough*average) / (votes + enough)))
	}
}
