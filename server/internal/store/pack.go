package store

import (
	"fmt"
	"slices"
	"strings"

	"lumiere-server/internal/pack"
)

// PackAsk is a trip: how long, how much room, and what it may be filled from.
type PackAsk struct {
	Minutes int
	Bytes   int64
	Private bool
	// Watching goes on with shows and films under way, Starred takes favourites not yet
	// watched, New the films added last.
	Watching, Starred, New bool
	// Skip names the video codecs the device can't play. Except names shows and titles
	// not wanted, Have titles the device holds already.
	Skip, Except, Have []string
}

const (
	packShows    = 8
	packEpisodes = 14
	packFilms    = 40
)

// packable is what every title taken has to be: whole, and of known size and length.
const packable = `COALESCE(i.missing, '') = '' AND i.size > 0 AND i.runtime_ticks > 0`

// Pack chooses what to take on a trip, show by show and then the films.
func (s *Store) Pack(ask PackAsk) ([]Item, error) {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return nil, err
	}
	b := packing{s: s, ask: ask, byID: map[string]Item{}, shows: map[string]bool{}, not: map[string]bool{}}
	b.room, b.roomArgs = rooms.Clause("i.library_id", ask.Private)
	for _, id := range append(append([]string{}, ask.Except...), ask.Have...) {
		b.not[id] = true
	}
	if ask.Watching {
		if err := b.watching(func(folder string) bool { return rooms.In(folder, ask.Private) }); err != nil {
			return nil, err
		}
	}
	if ask.Starred {
		if err := b.starred(); err != nil {
			return nil, err
		}
	}
	if ask.New {
		if err := b.films("1", "i.date_created DESC"); err != nil {
			return nil, err
		}
	}
	var out []Item
	for _, lane := range pack.Choose(b.lanes, ask.Minutes, ask.Bytes) {
		for _, t := range lane {
			out = append(out, b.byID[t.ID])
		}
	}
	return out, nil
}

// packing is one trip being put together.
type packing struct {
	s        *Store
	ask      PackAsk
	room     string
	roomArgs []any
	lanes    []pack.Lane
	byID     map[string]Item
	shows    map[string]bool
	not      map[string]bool
}

func (b *packing) watching(in func(folder string) bool) error {
	resume, err := b.s.Resume(true, 100)
	if err != nil {
		return err
	}
	next, err := b.s.NextUp("", 100)
	if err != nil {
		return err
	}
	var films []Item
	for _, it := range append(resume, next...) {
		switch {
		case !in(it.LibraryID):
		case it.Type == "Movie":
			films = append(films, it)
		case it.Type == "Episode" && len(b.shows) < packShows:
			if err := b.show(it.SeriesID, placeOf(it)); err != nil {
				return err
			}
		}
	}
	return b.add(films, false)
}

func placeOf(it Item) int {
	at := 0
	if it.ParentIndexNumber != nil {
		at = *it.ParentIndexNumber * 100000
	}
	if it.IndexNumber != nil {
		at += *it.IndexNumber
	}
	return at
}

// show adds a show's unwatched episodes from a place on, once.
func (b *packing) show(id string, from int) error {
	if id == "" || b.shows[id] || b.not[id] {
		return nil
	}
	b.shows[id] = true
	const next, order = `i.series_id = ? AND i.type = 'Episode' AND COALESCE(i.parent_index_number, 1) <> 0
		AND COALESCE(i.parent_index_number, 0) * 100000 + COALESCE(i.index_number, 0) >= ?`, "i.parent_index_number, i.index_number, i.sort_name"
	all, err := b.s.queryItems(fmt.Sprintf(`SELECT %s FROM item i LEFT JOIN user_data u ON u.item_id = i.id
		WHERE %s AND i.extra_type IS NULL AND COALESCE(u.played, 0) = 0 ORDER BY %s LIMIT %d`, itemColumns, next, order, packEpisodes), id, from)
	if err != nil {
		return err
	}
	episodes, err := b.read(next, order, packEpisodes, id, from)
	if err != nil {
		return err
	}
	// Up to the first that can't be taken: what follows it would give it away.
	can := map[int]bool{}
	for _, e := range episodes {
		can[placeOf(e)] = true
	}
	for _, e := range all {
		if !can[placeOf(e)] {
			at := placeOf(e)
			episodes = slices.DeleteFunc(episodes, func(o Item) bool { return placeOf(o) > at })
			break
		}
	}
	// Two copies of one episode are one episode.
	var one []Item
	for _, e := range episodes {
		if len(one) == 0 || e.IndexNumber == nil || placeOf(one[len(one)-1]) != placeOf(e) {
			one = append(one, e)
		}
	}
	return b.add(one, true)
}

func (b *packing) starred() error {
	const mine = `i.id IN (SELECT item_id FROM user_data WHERE is_favorite = 1)`
	rows, err := b.s.DB.Query(`SELECT i.id FROM item i WHERE i.type = 'Series' AND `+mine+` AND `+b.room+` ORDER BY RANDOM()`, b.roomArgs...)
	if err != nil {
		return err
	}
	var ids []string
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			rows.Close()
			return err
		}
		ids = append(ids, id)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return err
	}
	for at, held := 0, len(b.shows); at < len(ids) && len(b.shows)-held < packShows; at++ {
		if err := b.show(ids[at], 0); err != nil {
			return err
		}
	}
	return b.films(mine, "RANDOM()")
}

func (b *packing) films(where, order string) error {
	kinds := "i.type = 'Movie'"
	if b.ask.Private {
		kinds = "i.type IN ('Movie', 'Video')"
	}
	found, err := b.read(kinds+" AND "+where, order, packFilms)
	if err != nil {
		return err
	}
	return b.add(found, false)
}

func (b *packing) read(where, order string, limit int, args ...any) ([]Item, error) {
	skip := ""
	if len(b.ask.Skip) > 0 {
		skip = ` AND NOT EXISTS (SELECT 1 FROM stream v WHERE v.item_id = i.id AND v.type = 'Video' AND v.codec IN (` + placeholders(len(b.ask.Skip)) + `))`
	}
	args = append(args, b.roomArgs...)
	for _, codec := range b.ask.Skip {
		args = append(args, strings.ToLower(codec))
	}
	return b.s.queryItems(fmt.Sprintf(`SELECT %s FROM item i LEFT JOIN user_data u ON u.item_id = i.id
		WHERE %s AND %s AND i.extra_type IS NULL AND COALESCE(u.played, 0) = 0 AND %s%s ORDER BY %s LIMIT %d`, itemColumns, where, packable, b.room, skip, order, limit), args...)
}

func (b *packing) add(items []Item, ordered bool) error {
	lane := pack.Lane{Turn: 1, Ordered: ordered}
	if ordered {
		lane.Turn = 2
	}
	for _, it := range items {
		if b.not[it.ID] || it.RuntimeTicks == nil {
			continue
		}
		b.byID[it.ID] = it
		left := *it.RuntimeTicks
		if it.UserData != nil {
			left -= it.UserData.PositionTicks
		}
		lane.Titles = append(lane.Titles, pack.Title{ID: it.ID, Minutes: int(max(1, left/600_000_000)), Bytes: it.Size})
	}
	if len(lane.Titles) > 0 {
		b.lanes = append(b.lanes, lane)
	}
	return nil
}
