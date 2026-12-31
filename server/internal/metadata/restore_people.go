package metadata

import (
	"context"
	"errors"
	"slices"
	"sort"

	"lumiere-server/internal/store"
)

// face is a name whose portrait is lost. Two people can share a name, so the pictures
// TMDB has under it are tried until one is the picture that was lost.
type face struct {
	lost  []store.LostPicture
	seen  []string // paths met with in season listings, not tried yet
	tried map[string]bool
	other string // a picture under the name that is not the lost one
}

// findFaces sets apart the lost portraits, by the name each person is credited under.
func (r *Restorer) findFaces() error {
	r.faces = map[string]*face{}
	rows, err := r.Store.DB.Query(`SELECT DISTINCT person_id, name FROM person`)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var id, name string
		if err := rows.Scan(&id, &name); err != nil {
			return err
		}
		if l, ok := r.take(id, "Primary"); ok {
			if r.faces[name] == nil {
				r.faces[name] = &face{tried: map[string]bool{}}
			}
			r.faces[name].lost = append(r.faces[name].lost, l)
		}
	}
	return rows.Err()
}

// saw notes a picture of someone, met with while asking about something else.
func (r *Restorer) saw(name, path string) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if f := r.faces[name]; f != nil && path != "" && !slices.Contains(f.seen, path) {
		f.seen = append(f.seen, path)
	}
}

// casts tries the faces already met with, then asks for the cast of each title with a
// face still lost: those with the most of them first.
func (r *Restorer) casts() ([]job, error) {
	var jobs []job
	for name, f := range r.faces {
		if len(f.seen) > 0 {
			jobs = append(jobs, func(ctx context.Context) error { return r.tryFaces(ctx, name, f.seen) })
		}
	}
	if len(r.faces) == 0 {
		return nil, nil
	}
	rows, err := r.Store.DB.Query(`
		SELECT i.id, p.name FROM person p JOIN item i ON i.id = p.item_id
		WHERE i.type IN ('Series', 'Movie') AND ` + store.LookupAllowed("i"))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	names := map[string][]string{}
	for rows.Next() {
		var id, name string
		if err := rows.Scan(&id, &name); err != nil {
			return nil, err
		}
		if r.faces[name] != nil && r.where[id] != "" {
			names[id] = append(names[id], name)
		}
	}
	titles := make([]string, 0, len(names))
	for id := range names {
		titles = append(titles, id)
	}
	sort.Slice(titles, func(i, j int) bool { return len(names[titles[i]]) > len(names[titles[j]]) })
	for _, id := range titles {
		jobs = append(jobs, func(ctx context.Context) error { return r.cast(ctx, r.where[id], names[id]) })
	}
	return jobs, rows.Err()
}

func (r *Restorer) cast(ctx context.Context, where string, names []string) error {
	names = slices.DeleteFunc(names, func(name string) bool { return !r.faceless(name) })
	if len(names) == 0 {
		return nil
	}
	var faces map[string][]string
	err := r.ask(ctx, func() (err error) { faces, err = r.TMDB.faces(ctx, where); return err })
	if err != nil && !errors.Is(err, ErrNotFound) {
		r.mu.Lock()
		r.unsure = true
		r.mu.Unlock()
		return err
	}
	for _, name := range names {
		if err := r.tryFaces(ctx, name, faces[name]); err != nil {
			return err
		}
	}
	return nil
}

func (r *Restorer) faceless(name string) bool {
	r.mu.Lock()
	defer r.mu.Unlock()
	return r.faces[name] != nil && len(r.faces[name].lost) > 0
}

// tryFaces compares pictures under a name with the ones lost under it.
func (r *Restorer) tryFaces(ctx context.Context, name string, paths []string) error {
	for _, path := range paths {
		r.mu.Lock()
		f := r.faces[name]
		skip := len(f.lost) == 0 || f.tried[path]
		f.tried[path] = true
		r.mu.Unlock()
		if skip {
			continue
		}
		p, err := r.picture(ctx, "w185"+path)
		if errors.Is(err, ErrNotFound) {
			continue
		}
		if err != nil {
			r.mu.Lock()
			r.unsure = true
			r.mu.Unlock()
			return err
		}
		r.mu.Lock()
		i := slices.IndexFunc(f.lost, func(l store.LostPicture) bool { return l.Tag == p.Tag })
		var found store.LostPicture
		if i >= 0 {
			found = f.lost[i]
			f.lost = slices.Delete(f.lost, i, i+1)
		} else if f.other == "" {
			f.other = path
		}
		r.mu.Unlock()
		if i >= 0 {
			if err := r.Put(found, p); err != nil {
				return err
			}
		}
	}
	return nil
}

// lastFaces settles whoever is left once everything has been asked: their picture of
// today, or none.
func (r *Restorer) lastFaces() []job {
	var jobs []job
	for _, f := range r.faces {
		for _, l := range f.lost {
			switch {
			case f.other != "":
				jobs = append(jobs, func(ctx context.Context) error {
					p, err := r.picture(ctx, "w185"+f.other)
					if err != nil {
						return err
					}
					return r.Put(l, p)
				})
			case !r.unsure:
				jobs = append(jobs, func(context.Context) error { return r.None(l) })
			}
		}
	}
	return jobs
}

// faces is everyone credited on a title whom TMDB has a photo of, by name.
func (t *TMDB) faces(ctx context.Context, where string) (map[string][]string, error) {
	type credited struct {
		Name string `json:"name"`
		Path string `json:"profile_path"`
	}
	var payload struct {
		Cast []credited `json:"cast"`
		Crew []credited `json:"crew"`
	}
	path := "/3/" + where + "/credits"
	if where[:3] == "tv/" {
		path = "/3/" + where + "/aggregate_credits"
	}
	if err := t.get(ctx, path, nil, &payload); err != nil {
		return nil, err
	}
	out := map[string][]string{}
	for _, c := range append(payload.Cast, payload.Crew...) {
		if c.Path != "" && !slices.Contains(out[c.Name], c.Path) {
			out[c.Name] = append(out[c.Name], c.Path)
		}
	}
	return out, nil
}
