package metadata

import (
	"context"
	"errors"
	"sync"
	"sync/atomic"
	"time"

	"lumiere-server/internal/background"
)

// all runs the jobs, a few at a time. One that fails is left for another day; a refused
// key, or a run of failures, ends them all.
func (r *Restorer) all(ctx context.Context, jobs []job) error {
	ctx, stop := context.WithCancelCause(ctx)
	defer stop(nil)
	next := make(chan job)
	var failures atomic.Int32
	var workers sync.WaitGroup
	for range atOnce {
		workers.Add(1)
		background.Go("pictures", func() {
			defer workers.Done()
			for work := range next {
				err := errors.New("it panicked")
				background.Run("pictures", func() { err = work(ctx) })
				switch {
				case err == nil:
					failures.Store(0)
				case errors.Is(err, ErrKeyRejected):
					stop(err)
				case failures.Add(1) >= tooMany:
					stop(errNoAnswer)
				}
			}
		})
	}
	for _, work := range jobs {
		if !r.Wait() {
			stop(context.Canceled)
		}
		select {
		case next <- work:
		case <-ctx.Done():
		}
		if ctx.Err() != nil {
			break
		}
	}
	close(next)
	workers.Wait()
	return context.Cause(ctx)
}

// ask puts a question to TMDB, no faster than it allows.
func (r *Restorer) ask(ctx context.Context, question func() error) error {
	return patiently(ctx, func() error {
		select {
		case <-r.pace.C:
			return question()
		case <-ctx.Done():
			return ctx.Err()
		}
	})
}

// picture downloads one. Pictures come from another machine than answers do, and are not
// counted against what may be asked.
func (r *Restorer) picture(ctx context.Context, path string) (p Picture, err error) {
	err = patiently(ctx, func() (err error) { p, err = r.TMDB.Picture(ctx, path); return err })
	return p, err
}

// busyFor is how long TMDB is left alone when it says it is busy.
var busyFor = 10 * time.Second

func patiently(ctx context.Context, try func() error) error {
	for left := 3; ; left-- {
		err := try()
		if left == 0 || !errors.Is(err, ErrBusy) {
			return err
		}
		select {
		case <-time.After(busyFor):
		case <-ctx.Done():
			return ctx.Err()
		}
	}
}
