package store

import (
	"sort"
	"time"
)

// StatTitle is one film or show as the storage page weighs it: the bytes of
// every file under it, how much of it was watched, and how it was rated.
type StatTitle struct {
	ID      string  `json:"Id"`
	Name    string  `json:"Name"`
	Type    string  `json:"Type"`
	Library string  `json:"Library"`
	Bytes   int64   `json:"Bytes"`
	Files   int     `json:"Files"`
	Played  int     `json:"Played"` // files played
	Hours   float64 `json:"Hours"`
	Rating  float64 `json:"Rating,omitempty"`
	Year    int     `json:"Year,omitempty"`
	Added   string  `json:"Added,omitempty"`
	Last    string  `json:"LastPlayed,omitempty"`
}

// StatLibrary is one library's share of the disk.
type StatLibrary struct {
	ID     string `json:"Id"`
	Name   string `json:"Name"`
	Titles int    `json:"Titles"`
	Files  int    `json:"Files"`
	Bytes  int64  `json:"Bytes"`
}

// StatTitles reads every film and show with files, in one room: the private
// one's libraries or everything else. A title whose library belongs to no view
// is left out — the apps never show it, so it cannot be weighed against what
// they do (2026-12-21, the storage page).
func (s *Store) StatTitles(private bool, rooms LibraryRooms) ([]StatTitle, error) {
	rows, err := s.DB.Query(`
		WITH t AS (
			SELECT COALESCE(NULLIF(e.series_id, ''), e.id) AS tid,
			       SUM(e.size) AS bytes, COUNT(*) AS files,
			       COALESCE(SUM(e.runtime_ticks), 0) AS ticks,
			       SUM(COALESCE(u.played, 0)) AS played, MAX(u.last_played) AS last
			FROM item e LEFT JOIN user_data u ON u.item_id = e.id
			WHERE e.is_folder = 0 AND e.type IN ('Movie', 'Episode') AND e.size > 0
			  AND COALESCE(e.extra_type, '') = ''
			GROUP BY tid)
		SELECT i.id, i.name, i.type, COALESCE(i.library_id, ''), t.bytes, t.files, t.played, t.ticks,
		       COALESCE(i.community_rating, 0), COALESCE(i.production_year, 0),
		       COALESCE(i.date_created, ''), COALESCE(t.last, ''),
		       COALESCE(v.name, '')
		FROM t JOIN item i ON i.id = t.tid
		LEFT JOIN library_folder lf ON lf.folder_id = i.library_id
		LEFT JOIN item v ON v.id = lf.view_id
		WHERE i.type IN ('Movie', 'Series')
		GROUP BY i.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []StatTitle
	for rows.Next() {
		var t StatTitle
		var folder string
		var ticks int64
		if err := rows.Scan(&t.ID, &t.Name, &t.Type, &folder, &t.Bytes, &t.Files, &t.Played, &ticks,
			&t.Rating, &t.Year, &t.Added, &t.Last, &t.Library); err != nil {
			return nil, err
		}
		if _, known := rooms.View[folder]; !known || rooms.Private[folder] != private {
			continue
		}
		t.Hours = float64(ticks) / 36e9
		out = append(out, t)
	}
	return out, rows.Err()
}

// Stats is the storage page: what takes the room, and what could go.
type Stats struct {
	Bytes        int64         `json:"Bytes"`
	Files        int           `json:"Files"`
	Hours        float64       `json:"Hours"`
	Libraries    []StatLibrary `json:"Libraries"`
	Largest      []StatTitle   `json:"Largest"`
	LowestRated  []StatTitle   `json:"LowestRated"`  // per library, the worst first
	Watched      []StatTitle   `json:"Watched"`      // every file played, biggest first
	NeverWatched []StatTitle   `json:"NeverWatched"` // nothing played, a year on the shelf
	Heaviest     []StatTitle   `json:"Heaviest"`     // gigabytes per hour
}

// BuildStats ranks the titles. Pure: the clock and the list are given.
func BuildStats(titles []StatTitle, now time.Time, top int) Stats {
	var st Stats
	libs := map[string]*StatLibrary{}
	for _, t := range titles {
		st.Bytes += t.Bytes
		st.Files += t.Files
		st.Hours += t.Hours
		l := libs[t.Library]
		if l == nil {
			l = &StatLibrary{ID: t.Library, Name: t.Library}
			libs[t.Library] = l
		}
		l.Titles++
		l.Files += t.Files
		l.Bytes += t.Bytes
	}
	for _, l := range libs {
		st.Libraries = append(st.Libraries, *l)
	}
	sort.Slice(st.Libraries, func(i, j int) bool { return st.Libraries[i].Bytes > st.Libraries[j].Bytes })

	pick := func(keep func(StatTitle) bool, less func(a, b StatTitle) bool, n int) []StatTitle {
		var out []StatTitle
		for _, t := range titles {
			if keep(t) {
				out = append(out, t)
			}
		}
		sort.SliceStable(out, func(i, j int) bool { return less(out[i], out[j]) })
		if len(out) > n {
			out = out[:n]
		}
		return out
	}
	bigger := func(a, b StatTitle) bool { return a.Bytes > b.Bytes }
	all := func(StatTitle) bool { return true }
	st.Largest = pick(all, bigger, top)
	st.Watched = pick(func(t StatTitle) bool { return t.Played >= t.Files }, bigger, top)
	yearAgo := now.AddDate(-1, 0, 0)
	st.NeverWatched = pick(func(t StatTitle) bool {
		added, err := time.Parse(time.RFC3339, t.Added)
		return t.Played == 0 && t.Last == "" && err == nil && added.Before(yearAgo)
	}, bigger, top)
	perHour := func(t StatTitle) float64 { return float64(t.Bytes) / t.Hours }
	st.Heaviest = pick(func(t StatTitle) bool { return t.Hours >= 0.5 },
		func(a, b StatTitle) bool { return perHour(a) > perHour(b) }, top)
	for _, l := range st.Libraries {
		name := l.Name
		st.LowestRated = append(st.LowestRated, pick(
			func(t StatTitle) bool { return t.Library == name && t.Rating > 0 },
			func(a, b StatTitle) bool {
				if a.Rating != b.Rating {
					return a.Rating < b.Rating
				}
				return a.Bytes > b.Bytes
			}, top/2)...)
	}
	return st
}
