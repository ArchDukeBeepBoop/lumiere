package store

import (
	"slices"
	"sort"
)

// What making videos smaller has freed. A row is one video: the size it first had, and the
// size it has now. The row outlives the title, since what was freed stays freed.
const madeSmallerDDL = `
CREATE TABLE IF NOT EXISTS made_smaller (
    item_id    TEXT PRIMARY KEY,
    library_id TEXT NOT NULL,
    was_bytes  INTEGER NOT NULL,
    now_bytes  INTEGER NOT NULL,
    made_at    TEXT NOT NULL
)`

// NoteReplaced records that a video's file was replaced by another of the same video. Only one
// smaller by a twentieth counts: a remux saves a few bytes, and a better release none at all.
func NoteReplaced(db Execer, id string, was, now int64) error {
	if was <= 0 || now <= 0 || was == now {
		return nil
	}
	if _, err := db.Exec(`INSERT INTO made_smaller (item_id, library_id, was_bytes, now_bytes, made_at)
		SELECT id, COALESCE(library_id, ''), ?2, ?3, strftime('%Y-%m-%dT%H:%M:%SZ', 'now') FROM item WHERE id = ?1
		ON CONFLICT(item_id) DO UPDATE SET library_id = excluded.library_id, now_bytes = excluded.now_bytes, made_at = excluded.made_at`,
		id, was, now); err != nil {
		return err
	}
	_, err := db.Exec(`DELETE FROM made_smaller WHERE item_id = ? AND now_bytes * 20 > was_bytes * 19`, id)
	return err
}

// Smaller is one room's: what was freed, by which videos, and what would free the most next.
type Smaller struct {
	Freed  int64          `json:"Freed"`
	Videos int            `json:"Videos"`
	Made   []SmallerVideo `json:"Made"` // the newest first, of those still here
	Next   []SmallerNext  `json:"Next"` // empty until enough were made to judge by
}

type SmallerVideo struct {
	ID      string  `json:"Id"`
	Name    string  `json:"Name"`
	Show    string  `json:"Show,omitempty"`
	Season  int     `json:"Season,omitempty"`
	Episode int     `json:"Episode,omitempty"`
	Path    string  `json:"Path"`
	Library string  `json:"Library"` // the view's id, as the apps know it
	Was     int64   `json:"Was"`
	Now     int64   `json:"Now"`
	At      string  `json:"At"`
	Seconds float64 `json:"Seconds"`
}

type SmallerNext struct {
	ID      string `json:"Id"`
	Name    string `json:"Name"`
	Type    string `json:"Type"`
	Library string `json:"Library"`
	Files   int    `json:"Files"` // that would shrink
	Bytes   int64  `json:"Bytes"` // that they take now
	Frees   int64  `json:"Frees"` // likely
}

const (
	enoughToJudge = 5  // videos of one picture size
	mostSmaller   = 12 // titles to do next
	worthIt       = 4  // a quarter of a file at least
)

// weighed is one video, as far as its size goes.
type weighed struct {
	title      string
	bytes, was int64 // was: before it was made smaller, 0 where it wasn't
	hours      float64
	height     int
	codec      string
	name, typ  string
	view       string
}

// pictureSize puts pictures that need about the same into one group. Black bars cut off a film
// make 1080 lines 800, so its width would do as well, and is not always known.
func pictureSize(height int) int {
	switch {
	case height <= 0:
		return 0
	case height <= 576:
		return 1
	case height <= 720:
		return 2
	case height <= 1088:
		return 3
	}
	return 4
}

// likelyToFree judges each title by how this room's own videos came out: a file is not taken to
// go below the bytes an hour they need now, nor to lose a larger part than they lost. Pure.
func likelyToFree(videos []weighed) []SmallerNext {
	perHour, part := map[int][]float64{}, map[int][]float64{}
	for _, v := range videos {
		if size := pictureSize(v.height); v.was > 0 && v.hours > 0 && size > 0 {
			perHour[size] = append(perHour[size], float64(v.bytes)/v.hours)
			part[size] = append(part[size], float64(v.bytes)/float64(v.was))
		}
	}
	middle := func(of []float64) float64 {
		slices.Sort(of)
		return of[len(of)/2]
	}
	for size := range perHour {
		if len(perHour[size]) < enoughToJudge {
			delete(perHour, size)
			continue
		}
		perHour[size], part[size] = []float64{middle(perHour[size])}, []float64{middle(part[size])}
	}
	by := map[string]*SmallerNext{}
	for _, v := range videos {
		size := pictureSize(v.height)
		if v.was > 0 || v.hours <= 0 || v.codec == "av1" || perHour[size] == nil {
			continue
		}
		frees := v.bytes - int64(max(perHour[size][0]*v.hours, part[size][0]*float64(v.bytes)))
		if frees*worthIt < v.bytes {
			continue
		}
		t := by[v.title]
		if t == nil {
			t = &SmallerNext{ID: v.title, Name: v.name, Type: v.typ, Library: v.view}
			by[v.title] = t
		}
		t.Files++
		t.Bytes += v.bytes
		t.Frees += frees
	}
	out := []SmallerNext{}
	for _, t := range by {
		out = append(out, *t)
	}
	sort.Slice(out, func(i, j int) bool {
		if out[i].Frees != out[j].Frees {
			return out[i].Frees > out[j].Frees
		}
		return out[i].ID < out[j].ID
	})
	return out[:min(len(out), mostSmaller)]
}

// MadeSmaller answers for one room. A title is its show's room, and one in no library on any
// page is left out, as on the storage page.
func (s *Store) MadeSmaller(private bool, rooms LibraryRooms) (Smaller, error) {
	out := Smaller{Made: []SmallerVideo{}, Next: []SmallerNext{}}
	here := func(folder string) bool {
		_, known := rooms.View[folder]
		return known && rooms.In(folder, private)
	}
	freed, err := s.DB.Query(`SELECT library_id, was_bytes - now_bytes FROM made_smaller`)
	if err != nil {
		return out, err
	}
	defer freed.Close()
	for freed.Next() {
		var folder string
		var bytes int64
		if err := freed.Scan(&folder, &bytes); err != nil {
			return out, err
		}
		if here(folder) {
			out.Freed += bytes
			out.Videos++
		}
	}
	if err := freed.Err(); err != nil || out.Videos == 0 {
		return out, err
	}

	rows, err := s.DB.Query(`
		SELECT i.id, i.name, COALESCE(t.id, i.id), COALESCE(t.name, i.name), COALESCE(t.type, i.type),
		       COALESCE(t.library_id, i.library_id, ''), COALESCE(i.library_id, ''), COALESCE(i.path, ''),
		       i.type = 'Episode', COALESCE(i.parent_index_number, 0), COALESCE(i.index_number, 0),
		       COALESCE(i.size, 0), COALESCE(i.runtime_ticks, 0) / 36e9, COALESCE(v.height, 0), COALESCE(v.codec, ''),
		       COALESCE(m.was_bytes, 0), COALESCE(m.now_bytes, 0), COALESCE(m.made_at, '')
		FROM item i
		LEFT JOIN item t ON t.id = i.series_id AND i.type = 'Episode'
		LEFT JOIN made_smaller m ON m.item_id = i.id
		LEFT JOIN stream v ON v.item_id = i.id AND v.type = 'Video'
		     AND v.idx = (SELECT MIN(f.idx) FROM stream f WHERE f.item_id = i.id AND f.type = 'Video')
		WHERE i.is_folder = 0 AND i.type IN ('Movie', 'Episode', 'Video') AND i.extra_type IS NULL AND i.size > 0`)
	if err != nil {
		return out, err
	}
	defer rows.Close()
	var videos []weighed
	for rows.Next() {
		var w weighed
		var one SmallerVideo
		var folder, own string
		var episode bool
		var now int64
		if err := rows.Scan(&one.ID, &one.Name, &w.title, &w.name, &w.typ, &folder, &own, &one.Path,
			&episode, &one.Season, &one.Episode, &w.bytes, &w.hours, &w.height, &w.codec, &w.was, &now, &one.At); err != nil {
			return out, err
		}
		if !here(folder) || !here(own) {
			continue
		}
		w.view = rooms.View[folder]
		videos = append(videos, w)
		if w.was == 0 {
			continue
		}
		one.Was, one.Now, one.Library, one.Seconds = w.was, now, w.view, w.hours*3600
		if episode && w.title != one.ID {
			one.Show = w.name
		} else {
			one.Season, one.Episode = 0, 0
		}
		out.Made = append(out.Made, one)
	}
	if err := rows.Err(); err != nil {
		return out, err
	}
	sort.Slice(out.Made, func(i, j int) bool {
		a, b := out.Made[i], out.Made[j]
		switch {
		case a.At[:min(10, len(a.At))] != b.At[:min(10, len(b.At))]:
			return a.At > b.At
		case a.Show != b.Show:
			return a.Show < b.Show
		case a.Season != b.Season:
			return a.Season < b.Season
		case a.Episode != b.Episode:
			return a.Episode < b.Episode
		}
		return a.Path < b.Path
	})
	out.Next = likelyToFree(videos)
	return out, nil
}
