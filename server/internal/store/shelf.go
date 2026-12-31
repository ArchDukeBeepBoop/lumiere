package store

import (
	"sort"
	"strconv"
	"strings"
)

// ShelfTitle is a film, show or loose video of one library with everything it can be
// filtered and ordered by.
type ShelfTitle struct {
	ID, Name, OriginalName, SortName, Added, Released, LastPlayed string
	Year, Quarter                                                 int
	Rating                                                        float64
	Runtime                                                       int64
	Favourite, Incomplete, Watched, Started                       bool
	Genres, Studios, Countries, Tags                              []string
	Facts                                                         *TitleFacts
}

// Shelf reads a library's titles, by the id the apps know it by. An error is never a shorter list.
func (s *Store) Shelf(view string, facts Facts) ([]*ShelfTitle, error) {
	folders, err := s.resolveFolders(view)
	if err != nil {
		return nil, err
	}
	if len(folders) == 0 {
		folders = []string{view}
	}
	in, args := placeholders(len(folders)), make([]any, len(folders))
	for i, f := range folders {
		args[i] = f
	}
	var out []*ShelfTitle
	byID, isShow := map[string]*ShelfTitle{}, map[string]bool{}
	err = s.eachRowOf(`SELECT i.id, i.type, i.name, COALESCE(i.original_title, ''), COALESCE(NULLIF(i.sort_name, ''), i.name), COALESCE(i.date_created, ''), COALESCE(i.premiere_date, ''),
			COALESCE(i.production_year, 0), COALESCE(i.community_rating, 0), COALESCE(i.runtime_ticks, 0), COALESCE(i.missing, '') <> '',
			COALESCE(u.played, 0), COALESCE(u.position_ticks, 0) > 0, COALESCE(u.is_favorite, 0), COALESCE(u.last_played, '')
		FROM item i LEFT JOIN user_data u ON u.item_id = i.id
		WHERE i.library_id IN (`+in+`) AND i.type IN ('Movie', 'Series', 'Video') AND i.extra_type IS NULL`, args, func(scan func(...any) error) error {
		t, kind := &ShelfTitle{}, ""
		if err := scan(&t.ID, &kind, &t.Name, &t.OriginalName, &t.SortName, &t.Added, &t.Released, &t.Year, &t.Rating, &t.Runtime, &t.Incomplete,
			&t.Watched, &t.Started, &t.Favourite, &t.LastPlayed); err != nil {
			return err
		}
		if len(t.Released) >= 7 {
			// The year it came out; the one it is filed under where no date is known.
			if year, err := strconv.Atoi(t.Released[:4]); err == nil {
				t.Year = year
			}
			if month, err := strconv.Atoi(t.Released[5:7]); err == nil {
				t.Quarter = (month + 2) / 3
			}
		}
		if t.Facts = facts.Items[t.ID]; t.Facts == nil {
			t.Facts = &TitleFacts{}
		}
		for _, n := range t.Facts.Tags {
			t.Tags = append(t.Tags, facts.Tags[n])
		}
		isShow[t.ID] = kind == "Series"
		byID[t.ID], out = t, append(out, t)
		return nil
	})
	if err != nil {
		return nil, err
	}
	// A show is watched when nothing in it is left, whatever its own mark says.
	err = s.eachRowOf(`SELECT e.series_id, COUNT(*), SUM(COALESCE(u.played, 0)), MAX(COALESCE(u.position_ticks, 0)) > 0,
			MAX(COALESCE(e.missing, '') <> ''), MAX(COALESCE(u.last_played, ''))
		FROM item e LEFT JOIN user_data u ON u.item_id = e.id
		WHERE e.library_id IN (`+in+`) AND e.type = 'Episode' AND e.extra_type IS NULL AND e.series_id IS NOT NULL
		GROUP BY e.series_id`, args, func(scan func(...any) error) error {
		var id, last string
		var episodes, played int
		var under, broken bool
		if err := scan(&id, &episodes, &played, &under, &broken, &last); err != nil {
			return err
		}
		if t := byID[id]; t != nil && isShow[id] {
			t.Watched, t.Started = played == episodes, played > 0 || under
			t.Incomplete = t.Incomplete || broken
			t.LastPlayed = max(t.LastPlayed, last)
		}
		return nil
	})
	if err != nil {
		return nil, err
	}
	err = s.eachRowOf(`SELECT v.item_id, v.kind, v.value FROM item_value v JOIN item i ON i.id = v.item_id
		WHERE i.library_id IN (`+in+`) AND i.type IN ('Movie', 'Series', 'Video') AND v.kind IN ('genre', 'studio', 'country')`, args,
		func(scan func(...any) error) error {
			var id, kind, value string
			if err := scan(&id, &kind, &value); err != nil {
				return err
			}
			if t := byID[id]; t != nil {
				switch kind {
				case "genre":
					t.Genres = append(t.Genres, value)
				case "studio":
					t.Studios = append(t.Studios, value)
				case "country":
					t.Countries = append(t.Countries, value)
				}
			}
			return nil
		})
	return out, err
}

func (s *Store) eachRowOf(query string, args []any, take func(scan func(...any) error) error) error {
	rows, err := s.DB.Query(query, args...)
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

// ShelfOrder is a library's order. Name runs forwards and the rest from the most down.
type ShelfOrder string

// Arrange orders titles, those with nothing to go by last, and by name where two are equal.
func Arrange(titles []*ShelfTitle, by ShelfOrder) {
	figure := func(t *ShelfTitle) float64 { return 0 }
	word := func(t *ShelfTitle) string { return "" }
	switch strings.ToLower(string(by)) {
	case "added":
		word = func(t *ShelfTitle) string { return t.Added }
	case "released":
		word = func(t *ShelfTitle) string {
			if t.Released == "" && t.Year > 0 {
				return strconv.Itoa(t.Year)
			}
			return t.Released
		}
	case "watched":
		word = func(t *ShelfTitle) string { return t.LastPlayed }
	case "rated":
		figure = func(t *ShelfTitle) float64 { return t.Rating }
	case "best":
		figure = func(t *ShelfTitle) float64 { return float64(t.Facts.Best) }
	case "trending":
		figure = func(t *ShelfTitle) float64 { return float64(t.Facts.Trending) }
	case "month":
		figure = func(t *ShelfTitle) float64 { return float64(t.Facts.Month) }
	case "year":
		figure = func(t *ShelfTitle) float64 { return float64(t.Facts.Year) }
	case "popular":
		figure = func(t *ShelfTitle) float64 { return float64(t.Facts.Overall) }
	case "longest":
		figure = func(t *ShelfTitle) float64 { return float64(t.Runtime) }
	}
	sort.SliceStable(titles, func(i, j int) bool {
		a, b := titles[i], titles[j]
		if x, y := figure(a), figure(b); x != y {
			return x > y
		}
		if x, y := word(a), word(b); x != y {
			return x > y
		}
		if x, y := strings.ToLower(a.SortName), strings.ToLower(b.SortName); x != y {
			return x < y
		}
		return a.ID < b.ID
	})
}

// hydrateEpisodeFigures counts a show's own episodes and those watched, as its card says them. Specials
// are left out: "12 of 14 watched" of a season of 12 is what counting them made of it.
func (s *Store) hydrateEpisodeFigures(byID map[string]*Item) error {
	var shows []any
	for _, it := range byID {
		if it.Type == "Series" {
			shows = append(shows, it.ID)
		}
	}
	if len(shows) == 0 {
		return nil
	}
	return s.eachRowOf(`SELECT e.series_id, COUNT(*), SUM(COALESCE(u.played, 0)) FROM item e LEFT JOIN user_data u ON u.item_id = e.id
		WHERE e.series_id IN (`+placeholders(len(shows))+`) AND +e.type = 'Episode' AND e.extra_type IS NULL AND COALESCE(e.parent_index_number, 1) <> 0
		GROUP BY e.series_id`, shows, func(scan func(...any) error) error {
		var id string
		var episodes, watched int
		if err := scan(&id, &episodes, &watched); err != nil {
			return err
		}
		if it := byID[id]; it != nil {
			it.Episodes, it.EpisodesWatched = &episodes, &watched
		}
		return nil
	})
}
