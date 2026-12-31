package metadata

import (
	"context"
	"errors"
	"sort"

	"lumiere-server/internal/store"
)

// wasKind marks a title wearing another picture than the one it lost, with the lost
// one's fingerprint. TMDB leads with a different poster when its votes change; the
// earlier one is nearly always still among the rest.
const wasKind = "art:was:"

// mostTried is how many pictures are looked through for one that was lost. Every one
// there is, for one chosen by hand.
const mostTried = 24

// matches looks for the very picture, for each title that got another.
func (r *Restorer) matches() ([]job, error) {
	var jobs []job
	for _, l := range r.lost {
		if l.Folder() == "chosen" {
			jobs = append(jobs, func(ctx context.Context) error { return r.chosen(ctx, l) })
		}
	}
	rows, err := r.Store.DB.Query(`
		SELECT g.item_id, g.kind, g.idx, g.path, g.tag, v.value FROM item_value v
		JOIN image g ON g.item_id = v.item_id AND g.idx = 0 AND v.kind = '` + wasKind + `' || g.kind`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var l store.LostPicture
		var was string
		if err := rows.Scan(&l.Item, &l.Kind, &l.Idx, &l.Path, &l.Tag, &was); err != nil {
			return nil, err
		}
		// Hardly any came back the same: TMDB makes its files differently now, and no
		// amount of looking would find one.
		if r.where[l.Item] == "" || r.other > 4*(r.same+1) || l.Folder() == "chosen" {
			jobs = append(jobs, func(context.Context) error { r.Store.SetItemValue(l.Item, wasKind+l.Kind, ""); return nil })
			continue
		}
		jobs = append(jobs, func(ctx context.Context) error { return r.match(ctx, l, was) })
	}
	return jobs, rows.Err()
}

func (r *Restorer) match(ctx context.Context, l store.LostPicture, was string) error {
	p, _, err := r.search(ctx, l, was, mostTried)
	if err != nil {
		return err // the mark stays, for next time
	}
	if p.Tag == was {
		if err := r.write(l, p, Found); err != nil {
			return err
		}
	}
	r.Store.SetItemValue(l.Item, wasKind+l.Kind, "")
	return nil
}

// chosen looks for a picture someone picked from TMDB's, which are kept full size. One
// that is not there was a file of their own: TMDB's first takes its place.
func (r *Restorer) chosen(ctx context.Context, l store.LostPicture) error {
	var p Picture
	var first string
	if r.where[l.Item] != "" {
		var err error
		if p, first, err = r.search(ctx, l, l.Tag, 1000); err != nil {
			return err
		}
	}
	if p.Tag == l.Tag {
		return r.Put(l, p)
	}
	r.Log.Warn("pictures: one chosen by hand is not to be found again", "item", l.Item, "kind", l.Kind)
	if err := r.None(l); err != nil || first == "" {
		return err
	}
	size := "w780"
	if l.Kind == "Backdrop" {
		size = "w1280"
	}
	return r.fetchImage(l.Item, l.Kind, size+first)
}

// search goes through a title's pictures for the one with this fingerprint; the zero
// Picture is none of them. Also returns the first there is.
func (r *Restorer) search(ctx context.Context, l store.LostPicture, tag string, most int) (found Picture, first string, err error) {
	var paths []string
	err = r.ask(ctx, func() (err error) { paths, err = r.TMDB.pictures(ctx, r.where[l.Item], l.Kind); return err })
	if errors.Is(err, ErrNotFound) || err == nil && len(paths) == 0 {
		return Picture{}, "", nil
	}
	if err != nil {
		return Picture{}, "", err
	}
	size := "w780"
	switch {
	case l.Folder() == "chosen":
		size = "original"
	case l.Kind == "Backdrop":
		size = "w1280"
	case l.Folder() == "identified":
		size = "w342"
	}
	for i, path := range paths {
		if i == most {
			break
		}
		p, err := r.picture(ctx, size+path)
		if err != nil && !errors.Is(err, ErrNotFound) {
			return Picture{}, "", err
		}
		if err == nil && p.Tag == tag {
			return p, paths[0], nil
		}
	}
	return Picture{}, paths[0], nil
}

// pictures lists every poster or backdrop TMDB has of a title, the likeliest to have led
// first: English posters and wordless backdrops, then the other way about, then the rest,
// each by votes as TMDB sends them.
func (t *TMDB) pictures(ctx context.Context, where, kind string) ([]string, error) {
	var payload struct {
		Posters   []tmdbImage `json:"posters"`
		Backdrops []tmdbImage `json:"backdrops"`
	}
	if err := t.get(ctx, "/3/"+where+"/images", nil, &payload); err != nil {
		return nil, err
	}
	list, order := payload.Posters, map[string]int{"en": 0, "": 1}
	if kind == "Backdrop" {
		list, order = payload.Backdrops, map[string]int{"": 0, "en": 1}
	}
	rank := func(i int) int {
		if at, ok := order[list[i].Language]; ok {
			return at
		}
		return 2
	}
	at := make([]int, len(list))
	for i := range at {
		at[i] = i
	}
	sort.SliceStable(at, func(i, j int) bool { return rank(at[i]) < rank(at[j]) })
	paths := make([]string, len(list))
	for i, from := range at {
		paths[i] = list[from].FilePath
	}
	return paths, nil
}
