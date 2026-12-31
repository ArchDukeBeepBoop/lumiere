package metadata

import (
	"context"
	"errors"
	"fmt"

	"lumiere-server/internal/store"
)

// listing is one season to ask about: its poster and its episodes' stills come in the
// one answer.
type listing struct {
	SeasonBatch
	posters []store.LostPicture
	stills  map[int][]store.LostPicture
}

// listings asks about each season with a poster or a still lost, posters first.
func (r *Restorer) listings() ([]job, error) {
	byKey := map[string]*listing{}
	var order []*listing
	at := func(b SeasonBatch) *listing {
		key := fmt.Sprint(b.TmdbID, "/", b.Season, "/", b.Group)
		if byKey[key] == nil {
			byKey[key] = &listing{SeasonBatch: b, stills: map[int][]store.LostPicture{}}
			order = append(order, byKey[key])
		}
		return byKey[key]
	}
	seasons, err := r.seasons("", -1)
	if err != nil {
		return nil, err
	}
	for _, s := range seasons {
		r.where[s.ID] = fmt.Sprintf("tv/%s/season/%d", s.TmdbID, s.Number)
		if l, ok := r.take(s.ID, "Primary"); ok {
			of := at(SeasonBatch{TmdbID: s.TmdbID, Season: s.Number})
			of.posters = append(of.posters, l)
		}
	}
	batches, err := r.episodes("", -1)
	if err != nil {
		return nil, err
	}
	for _, b := range batches {
		for number, id := range b.each() {
			if l, ok := r.take(id, "Primary"); ok {
				of := at(b)
				of.stills[number] = append(of.stills[number], l)
			}
		}
	}
	jobs := make([]job, len(order))
	for i, of := range order {
		jobs[i] = func(ctx context.Context) error { return r.season(ctx, of) }
	}
	return jobs, nil
}

func (r *Restorer) season(ctx context.Context, of *listing) error {
	var answer Season
	err := r.ask(ctx, func() (err error) {
		if of.Group == "" {
			answer, err = r.TMDB.Season(ctx, of.TmdbID, of.Season)
			return err
		}
		answer.Episodes, err = r.seasonFacts(ctx, of.SeasonBatch)
		return err
	})
	if err != nil && !errors.Is(err, ErrNotFound) {
		return err
	}
	for number, ls := range of.stills {
		// Only what a still needs is kept until its turn: the listings of a whole library,
		// with everyone in them, are hundreds of megabytes.
		about := EpisodeFacts{StillPath: answer.Episodes[number].StillPath, Name: answer.Episodes[number].Name}
		for _, l := range ls {
			r.after(func(ctx context.Context) error { return r.still(ctx, l, about) })
		}
	}
	for _, episode := range answer.Episodes {
		for _, c := range episode.Credits {
			r.saw(c.Name, c.ProfilePath)
		}
	}
	for _, l := range of.posters {
		if err := r.place(ctx, l, "w780", answer.Poster); err != nil {
			return err
		}
	}
	return nil
}

// still puts one episode's picture back. A different one is only taken when TMDB's entry
// of that number is this episode: its numbering may have moved since.
func (r *Restorer) still(ctx context.Context, l store.LostPicture, f EpisodeFacts) error {
	if f.StillPath == "" {
		return r.None(l)
	}
	p, err := r.picture(ctx, "w780"+f.StillPath)
	if errors.Is(err, ErrNotFound) || err == nil && p.Tag != l.Tag && !r.isSameEpisode(l.Item, f) {
		return r.None(l)
	}
	if err != nil {
		return err
	}
	return r.Put(l, p)
}
