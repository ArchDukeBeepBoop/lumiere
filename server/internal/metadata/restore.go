package metadata

import (
	"context"
	"errors"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
)

// Restorer downloads again the TMDB pictures whose files are gone.
//
// A picture's tag is the fingerprint of its file, so the record says whether what comes
// back is the same picture. When TMDB leads with another one now, that one goes up at
// once, and the earlier one is looked for among the rest it has, last of all. See
// restore_match.go.
type Restorer struct {
	*Enricher
	// Wait holds while something plays; false ends the work.
	Wait func() bool
	// Told hears how each picture ended.
	Told func(Outcome)

	pace *time.Ticker
	mu   sync.Mutex
	// lost is what nothing has been asked about yet. A question that got no answer leaves
	// its picture on record, so the next run asks again.
	lost        map[picture]store.LostPicture
	where       map[string]string // item → its place at TMDB, "tv/100/season/2"
	later       []job
	faces       map[string]*face // by name
	unsure      bool             // a cast could not be read, so a face not found may yet be
	same, other int              // of titles' posters and backdrops
}

// Outcome is how a lost picture ended.
type Outcome int

const (
	Same    Outcome = iota // the very picture that was lost
	Another                // the one its source shows now
	Found                  // the very picture after all, in place of another
	None                   // its source has none: the record is dropped, for another pass to fill
)

type picture struct{ item, kind string }

type job func(context.Context) error

const (
	atOnce  = 6  // downloads under way together
	tooMany = 12 // failures in a row before it is TMDB, or the network, that is away
)

// apart is the time between questions: half as many as TMDB allows.
var apart = 40 * time.Millisecond

var errNoAnswer = errors.New("TMDB is not answering")

// Run goes through them: posters, seasons, backdrops and stills, then faces. An error
// means it could not finish; what is left is still on record, and still lost.
func (r *Restorer) Run(ctx context.Context, lost []store.LostPicture) error {
	r.lost, r.where = map[picture]store.LostPicture{}, map[string]string{}
	for _, l := range lost {
		r.lost[picture{l.Item, l.Kind}] = l
	}
	r.pace = time.NewTicker(apart)
	defer r.pace.Stop()
	if err := r.findFaces(); err != nil {
		return err
	}
	for _, step := range []func() ([]job, error){r.titles, r.listings, r.waiting, r.casts, r.unfound, r.matches} {
		jobs, err := step()
		if err != nil {
			return err
		}
		if err := r.all(ctx, jobs); err != nil {
			return err
		}
	}
	return nil
}

// titles asks about each show, film and film series with a poster or backdrop lost.
func (r *Restorer) titles() ([]job, error) {
	rows, err := r.Store.DB.Query(`
		SELECT item.id, item.type, v.value FROM item
		JOIN item_value v ON v.item_id = item.id
		 AND v.kind = CASE item.type WHEN 'BoxSet' THEN 'tmdb_collection' ELSE 'provider:Tmdb' END
		WHERE item.type IN ('Series', 'Movie', 'BoxSet') AND v.value <> '' AND ` + store.LookupAllowedClause + `
		ORDER BY item.type = 'BoxSet', item.date_created DESC`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var jobs []job
	for rows.Next() {
		var id, kind, tmdb string
		if err := rows.Scan(&id, &kind, &tmdb); err != nil {
			return nil, err
		}
		r.where[id] = map[string]string{"Series": "tv/", "Movie": "movie/", "BoxSet": "collection/"}[kind] + tmdb
		poster, wantsPoster := r.take(id, "Primary")
		backdrop, wantsBackdrop := r.take(id, "Backdrop")
		if wantsPoster || wantsBackdrop {
			jobs = append(jobs, func(ctx context.Context) error {
				var art titleArt
				err := r.ask(ctx, func() (err error) { art, err = r.TMDB.titleArt(ctx, r.where[id]); return err })
				if err != nil && !errors.Is(err, ErrNotFound) {
					return err
				}
				if wantsBackdrop {
					r.after(func(ctx context.Context) error { return r.place(ctx, backdrop, "w1280", art.Backdrop) })
				}
				if wantsPoster {
					return r.place(ctx, poster, "w780", art.Poster)
				}
				return nil
			})
		}
	}
	return jobs, rows.Err()
}

// titleArt is what a title, a season or a film series leads with.
type titleArt struct {
	Poster   string `json:"poster_path"`
	Backdrop string `json:"backdrop_path"`
}

func (t *TMDB) titleArt(ctx context.Context, where string) (art titleArt, err error) {
	return art, t.get(ctx, "/3/"+where, nil, &art)
}

// place puts TMDB's picture where the lost one was; "" is TMDB having none.
func (r *Restorer) place(ctx context.Context, l store.LostPicture, size, path string) error {
	if path == "" {
		return r.None(l)
	}
	if l.Folder() == "identified" {
		// The size the app's Identify asks for.
		if p, err := r.picture(ctx, "w342"+path); err == nil && p.Tag == l.Tag {
			return r.Put(l, p)
		}
	}
	p, err := r.picture(ctx, size+path)
	if errors.Is(err, ErrNotFound) {
		return r.None(l)
	}
	if err != nil {
		return err
	}
	if p.Tag != l.Tag {
		r.Store.SetItemValue(l.Item, wasKind+l.Kind, l.Tag)
	}
	r.count(p.Tag == l.Tag)
	return r.Put(l, p)
}

// Put gives a lost picture's place to p, and says how that ended.
func (r *Restorer) Put(l store.LostPicture, p Picture) error {
	outcome := Another
	if p.Tag == l.Tag {
		outcome = Same
	}
	return r.write(l, p, outcome)
}

// write puts a picture where another was. The same picture leaves the record as it is,
// so what clients kept of it stays good.
func (r *Restorer) write(l store.LostPicture, p Picture, outcome Outcome) error {
	if still, err := r.Store.StillLost(l); err != nil || !still {
		return err // another was chosen, or found, since
	}
	at := l.Path
	if p.Tag != l.Tag {
		at = strings.TrimSuffix(l.Path, filepath.Ext(l.Path)) + p.Ext
	}
	if err := os.MkdirAll(filepath.Dir(at), 0o700); err != nil {
		return err
	}
	if err := safefs.WriteFile(r.ImageDir, at, p.Body, 0o600); err != nil {
		return err
	}
	if p.Tag != l.Tag {
		if err := r.Store.ReplaceLost(l, at, p.Tag); err != nil {
			return err
		}
	}
	r.Told(outcome)
	return nil
}

// None is for a picture its source has no longer: the record goes, so that another pass
// can find the title one.
func (r *Restorer) None(l store.LostPicture) error {
	r.Told(None)
	return r.Store.DropLost(l)
}

// unfound drops what TMDB cannot be asked about: a title it was never matched to, or is
// no longer.
func (r *Restorer) unfound() ([]job, error) {
	jobs := r.lastFaces()
	for _, l := range r.lost {
		// A hand-picked one is looked for among all there are. See chosen.
		if l.Folder() != "chosen" {
			jobs = append(jobs, func(context.Context) error { return r.None(l) })
		}
	}
	return jobs, nil
}

// take is the lost picture of an item, once: for whoever asks about it.
func (r *Restorer) take(item, kind string) (store.LostPicture, bool) {
	l, ok := r.lost[picture{item, kind}]
	if !ok || l.Folder() == "chosen" {
		return store.LostPicture{}, false
	}
	delete(r.lost, picture{item, kind})
	return l, true
}

func (r *Restorer) count(same bool) {
	r.mu.Lock()
	if same {
		r.same++
	} else {
		r.other++
	}
	r.mu.Unlock()
}

func (r *Restorer) after(j job) {
	r.mu.Lock()
	r.later = append(r.later, j)
	r.mu.Unlock()
}

// waiting is what the steps before put off.
func (r *Restorer) waiting() ([]job, error) {
	jobs := r.later
	r.later = nil
	return jobs, nil
}
