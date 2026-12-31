package store

import (
	"math"
	"math/rand/v2"
	"slices"
	"sort"
	"strings"
)

// RadioSeed is what a station is built from: a track, an album or an artist
// (ID), a genre, a decade, or one of the named stations.
type RadioSeed struct {
	ID      string
	Genre   string
	Decade  int
	Station string // "you", "unplayed" or "library"
}

type radioTrack struct {
	id, album, name string
	artist          string // folded: the album artist, or the credit
	genres          []string
	year, plays     int
	favourite       bool
}

// MusicRadio is a run of tracks that go with the seed, as ids in playing
// order, leaving out the ones in exclude. Empty when nothing goes with it.
func (s *Store) MusicRadio(parentID string, seed RadioSeed, exclude []string, limit int, rnd *rand.Rand) ([]string, error) {
	tracks, err := s.radioTracks(parentID)
	if err != nil {
		return nil, err
	}
	near := map[string]bool{}
	if seed.ID != "" {
		works, err := s.artistWorks([]string{seed.ID}) // empty unless it is an artist
		if err != nil {
			return nil, err
		}
		for _, id := range append(works, seed.ID) {
			near[id] = true
		}
	}
	return pickRadio(tracks, seed, near, exclude, limit, rnd), nil
}

func (s *Store) radioTracks(parentID string) ([]radioTrack, error) {
	in, scope, err := s.libraryScope(parentID)
	if err != nil {
		return nil, err
	}
	rows, err := s.DB.Query(`
		SELECT t.id, COALESCE(t.parent_id, ''), t.name, COALESCE(NULLIF(t.album_artist, ''), t.artists, ''),
		       COALESCE(t.production_year, 0), COALESCE(u.play_count, 0), COALESCE(u.is_favorite, 0),
		       COALESCE((SELECT group_concat(v.value, '|') FROM item_value v WHERE v.item_id = t.id AND v.kind = 'genre'), '')
		FROM item t LEFT JOIN user_data u ON u.item_id = t.id
		WHERE t.type = 'Audio' AND t.library_id IN (`+in+`) ORDER BY t.id`, scope...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []radioTrack
	for rows.Next() {
		var t radioTrack
		var genres string
		if err := rows.Scan(&t.id, &t.album, &t.name, &t.artist, &t.year, &t.plays, &t.favourite, &genres); err != nil {
			return nil, err
		}
		t.artist = sqliteLower(featuring.Split(t.artist, 2)[0])
		for _, g := range strings.Split(genres, "|") {
			if g = strings.ToLower(strings.TrimSpace(g)); g != "" {
				t.genres = append(t.genres, g)
			}
		}
		out = append(out, t)
	}
	return out, rows.Err()
}

// pickRadio chooses and orders a station. A track scores by the genres it
// shares with the seed — a rare genre says more than "Rock" — by being near it
// in years, a little for the same artist, and a little by chance, so the same
// seed is not the same hour twice. Pure.
func pickRadio(tracks []radioTrack, seed RadioSeed, near map[string]bool, exclude []string, limit int, rnd *rand.Rand) []string {
	skip := map[string]bool{}
	for _, id := range exclude {
		skip[id] = true
	}
	inSeed := func(t radioTrack) bool {
		switch {
		case seed.ID != "":
			return near[t.id] || t.album == seed.ID
		case seed.Station == "you":
			return t.plays > 0 || t.favourite
		}
		return false
	}
	common := map[string]float64{}
	taste, artists := map[string]float64{}, map[string]bool{}
	years, dated, seeds := 0, 0, 0
	for _, t := range tracks {
		for _, g := range t.genres {
			common[g]++
		}
		if !inSeed(t) {
			continue
		}
		seeds++
		artists[t.artist] = true
		for _, g := range t.genres {
			taste[g]++
		}
		if t.year > 0 {
			years += t.year
			dated++
		}
	}
	if (seed.ID != "" || seed.Station == "you") && seeds == 0 {
		return nil
	}
	// One song carries a genre or two. What else its artist plays fills in the
	// rest, more quietly, so there is more to a station than one narrow label.
	for _, t := range tracks {
		if !inSeed(t) && artists[t.artist] {
			for _, g := range t.genres {
				taste[g] += 0.3
			}
		}
	}
	rarity := func(g string) float64 { return math.Log(1 + float64(len(tracks))/common[g]) }
	var best float64
	for g, n := range taste {
		taste[g] = n * rarity(g)
		best += taste[g]
	}

	type scored struct {
		radioTrack
		score float64
	}
	var pool []scored
	for _, t := range tracks {
		if skip[t.id] || t.id == seed.ID {
			continue
		}
		score := rnd.Float64() * 0.35
		switch {
		case seed.Genre != "":
			if !hasGenre(t.genres, seed.Genre) {
				continue
			}
		case seed.Decade > 0:
			if t.year < seed.Decade || t.year > seed.Decade+9 {
				continue
			}
		case seed.Station == "unplayed":
			if t.plays > 0 {
				continue
			}
		case seed.Station == "library":
			// Everything has its chance.
		default:
			var shared float64
			for _, g := range t.genres {
				shared += taste[g]
			}
			if best > 0 {
				shared /= best
			}
			if shared == 0 && !artists[t.artist] {
				continue
			}
			score += shared
			if artists[t.artist] {
				score += 0.25
			}
			if dated > 0 && t.year > 0 {
				score += 0.3 * math.Exp(-math.Abs(float64(t.year)-float64(years)/float64(dated))/8)
			}
		}
		if t.favourite {
			score += 0.1
		}
		pool = append(pool, scored{t, score})
	}
	sort.SliceStable(pool, func(i, j int) bool { return pool[i].score > pool[j].score })

	return spread(len(pool), limit, func(i int) (string, string, string) {
		return pool[i].id, pool[i].artist, pool[i].name
	})
}

// spread takes the best first, but spaces the artists out: not one of the last
// three heard, and no more than a fifth of the station, while anyone else is
// left. Then the one heard longest ago. A song held twice — the single and the
// album — is played once. Pure.
func spread(count, limit int, at func(int) (id, artist, name string)) []string {
	var out []string
	used := make([]bool, count)
	heard, times, last := map[string]bool{}, map[string]int{}, map[string]int{}
	most := max(limit/5, 2)
	for len(out) < limit {
		pick, oldest := -1, -1
		for i := 0; i < count; i++ {
			if used[i] {
				continue
			}
			_, artist, name := at(i)
			if heard[artist+"\x00"+sqliteLower(name)] {
				used[i] = true
				continue
			}
			when, before := last[artist]
			if times[artist] < most && (!before || len(out)-when > 3) {
				pick = i
				break
			}
			if _, a, _ := at(max(oldest, 0)); oldest < 0 || when < last[a] {
				oldest = i
			}
		}
		if pick < 0 {
			pick = oldest
		}
		if pick < 0 {
			break
		}
		id, artist, name := at(pick)
		used[pick] = true
		heard[artist+"\x00"+sqliteLower(name)] = true
		times[artist]++
		last[artist] = len(out)
		out = append(out, id)
	}
	return out
}

func hasGenre(genres []string, want string) bool {
	return slices.Contains(genres, strings.ToLower(strings.TrimSpace(want)))
}
