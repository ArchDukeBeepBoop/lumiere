package store

import (
	"fmt"
	"hash/fnv"
	"sort"
	"strings"
)

// MusicShelves are the rows the Music page can ask for by name.
var MusicShelves = map[string]bool{
	"topalbums": true, "topsongs": true, "played": true, "added": true, "rediscover": true,
}

// shelfAlbum is an album with its tracks' listening added up.
type shelfAlbum struct {
	id, name, artist, added, lastPlayed string
	cover                               bool
	plays, favourites, tracks           int
}

type shelfTrack struct {
	id, album, name, lastPlayed string
	plays                       int
	favourite                   bool
}

// MusicShelf is a row of a music library, as ids in order. day changes what
// "rediscover" picks, so the row holds still for a day.
func (s *Store) MusicShelf(parentID, kind, day string, limit int) ([]string, error) {
	in, scope, err := s.libraryScope(parentID)
	if err != nil {
		return nil, err
	}
	rows, err := s.DB.Query(`
		SELECT t.id, COALESCE(t.parent_id, ''), t.name, COALESCE(u.last_played, ''),
		       COALESCE(u.play_count, 0), COALESCE(u.is_favorite, 0)
		FROM item t LEFT JOIN user_data u ON u.item_id = t.id
		WHERE t.type = 'Audio' AND t.library_id IN (`+in+`)`, scope...)
	if err != nil {
		return nil, err
	}
	var tracks []shelfTrack
	for rows.Next() {
		var t shelfTrack
		if err := rows.Scan(&t.id, &t.album, &t.name, &t.lastPlayed, &t.plays, &t.favourite); err != nil {
			rows.Close()
			return nil, err
		}
		tracks = append(tracks, t)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}
	if kind == "topsongs" {
		return topSongs(tracks, limit), nil
	}
	rows, err = s.DB.Query(`
		SELECT a.id, a.name, COALESCE(a.album_artist, ''), COALESCE(a.date_created, ''), COALESCE(u.is_favorite, 0),
		       EXISTS (SELECT 1 FROM image m WHERE m.item_id = a.id AND m.kind = 'Primary')
		FROM item a LEFT JOIN user_data u ON u.item_id = a.id
		WHERE a.type = 'MusicAlbum' AND a.library_id IN (`+in+`)`, scope...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var albums []shelfAlbum
	for rows.Next() {
		var a shelfAlbum
		if err := rows.Scan(&a.id, &a.name, &a.artist, &a.added, &a.favourites, &a.cover); err != nil {
			return nil, err
		}
		albums = append(albums, a)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return shelveAlbums(albums, tracks, kind, day, limit)
}

// topSongs is the songs played, most first. Only those: ten songs nobody has
// played are not a chart. Pure.
func topSongs(tracks []shelfTrack, limit int) []string {
	var played []shelfTrack
	for _, t := range tracks {
		if t.plays > 0 {
			played = append(played, t)
		}
	}
	sort.Slice(played, func(i, j int) bool {
		a, b := played[i], played[j]
		switch {
		case a.plays != b.plays:
			return a.plays > b.plays
		case a.favourite != b.favourite:
			return a.favourite
		case a.lastPlayed != b.lastPlayed:
			return a.lastPlayed > b.lastPlayed
		}
		return a.id < b.id
	})
	var ids []string
	for _, t := range played {
		if len(ids) == limit {
			break
		}
		ids = append(ids, t.id)
	}
	return ids
}

// shelveAlbums orders albums for one shelf. Pure.
func shelveAlbums(albums []shelfAlbum, tracks []shelfTrack, kind, day string, limit int) ([]string, error) {
	at := map[string]int{}
	for i, a := range albums {
		at[a.id] = i
	}
	for _, t := range tracks {
		i, ok := at[t.album]
		if !ok {
			continue
		}
		a := &albums[i]
		a.tracks++
		a.plays += t.plays
		if t.favourite {
			a.favourites++
		}
		if t.lastPlayed > a.lastPlayed && t.plays > 0 {
			a.lastPlayed = t.lastPlayed
		}
	}
	var keep func(shelfAlbum) bool
	var before func(a, b shelfAlbum) bool
	switch kind {
	case "topalbums":
		keep = func(a shelfAlbum) bool { return a.plays > 0 || !isVarious(a.artist) }
		before = func(a, b shelfAlbum) bool {
			if a.plays != b.plays {
				return a.plays > b.plays
			}
			if a.favourites != b.favourites {
				return a.favourites > b.favourites
			}
			return a.tracks > b.tracks
		}
	case "played":
		keep = func(a shelfAlbum) bool { return a.plays > 0 }
		before = func(a, b shelfAlbum) bool { return a.lastPlayed > b.lastPlayed }
	case "added":
		keep = func(shelfAlbum) bool { return true }
		before = func(a, b shelfAlbum) bool { return a.added > b.added }
	case "rediscover":
		keep = func(a shelfAlbum) bool { return a.plays == 0 && a.cover }
		before = func(a, b shelfAlbum) bool { return dayOrder(day, a.id) < dayOrder(day, b.id) }
	default:
		return nil, fmt.Errorf("no music shelf %q", kind)
	}
	var kept []shelfAlbum
	for _, a := range albums {
		if a.tracks > 0 && keep(a) {
			kept = append(kept, a)
		}
	}
	sort.Slice(kept, func(i, j int) bool {
		a, b := kept[i], kept[j]
		if before(a, b) {
			return true
		}
		if before(b, a) {
			return false
		}
		if a.name != b.name {
			return a.name < b.name
		}
		return a.id < b.id
	})
	var ids []string
	for _, a := range kept {
		if len(ids) == limit {
			break
		}
		ids = append(ids, a.id)
	}
	return ids, nil
}

// isVarious says whether an album artist is the label for "several".
func isVarious(name string) bool {
	switch strings.ToLower(strings.TrimSpace(name)) {
	case "various artists", "various", "va":
		return true
	}
	return false
}

// dayOrder is a shuffle that comes out the same all day.
func dayOrder(day, id string) uint32 {
	h := fnv.New32a()
	h.Write([]byte(day + id))
	return h.Sum32()
}
