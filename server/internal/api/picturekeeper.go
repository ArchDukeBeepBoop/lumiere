package api

import (
	"log/slog"
	"os"
	"path/filepath"
	"sync"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// PictureKeeper brings back pictures whose files are gone, each from where it came from. A
// record of a picture says nothing about its file: a cleaner can empty the folder.
//
// Pictures from the web and pictures taken from the media are separate rounds. The first
// takes about an hour for a whole library; the second waits for the drive to be in use, and
// can take a day.
type PictureKeeper struct {
	Meta       *MetadataHandler
	Containers ContainerHandler
	Suggest    CollectionSuggestHandler
	Artists    *ArtistPhotos
	// Copies are the folders hand-picked pictures are copied to each night. See
	// store.CopyChosen.
	Copies []string
	tmdb   *metadata.TMDB // for tests; else one with the server's own key

	web, media round
	mu         sync.Mutex
	wanted     []string // paths asked for and not there, the latest last
}

// round is one of the two kinds of work.
type round struct {
	name    string
	folders map[string]string // each folder it answers for, and the source of what is in it
	run     func(*metadata.Restorer, map[string][]store.LostPicture)
	wake    chan struct{}
	of      int // how many were missing when it began
	left    int
	ended   map[metadata.Outcome]int
}

const (
	afterStart = 10 * time.Second
	// between is the least time from one round to the next: a source that is away is not
	// asked again at every click.
	between = 10 * time.Minute
	anyway  = 24 * time.Hour
)

// Start looks for lost pictures shortly after the server starts, and again whenever one is
// asked for.
func (k *PictureKeeper) Start() {
	k.prepare()
	background.Go("pictures", func() { k.keep(&k.web) })
	background.Go("pictures from the media", func() { k.keep(&k.media) })
}

func (k *PictureKeeper) prepare() {
	k.web = round{name: "web", run: k.fromTheWeb, wake: make(chan struct{}, 1), folders: map[string]string{
		"metadata": "tmdb", "episodes": "tmdb", "identified": "tmdb", "chosen": "tmdb",
		"anilist": "anilist", "seasons": "anilist", "franchises": "anilist",
		"artists": "wikimedia", "mosaic": "made", "themes": "made",
	}}
	k.media = round{name: "media", run: k.fromTheMedia, wake: make(chan struct{}, 1), folders: map[string]string{
		"covers": "covers", "frames": "frames",
	}}
}

// Lost is told the path of a picture that was asked for and is not there. It must not wait.
func (k *PictureKeeper) Lost(path string) {
	k.mu.Lock()
	defer k.mu.Unlock()
	if k.wanted = append(k.wanted, path); len(k.wanted) > 200 {
		k.wanted = k.wanted[1:]
	}
	k.web.nudge()
	k.media.nudge()
}

func (r *round) nudge() {
	select {
	case r.wake <- struct{}{}:
	default:
	}
}

// Left is how many pictures are still to come back, of how many. Zero when none is missing.
func (k *PictureKeeper) Left() (left, of int) {
	k.mu.Lock()
	defer k.mu.Unlock()
	return k.web.left + k.media.left, k.web.of + k.media.of
}

func (k *PictureKeeper) keep(r *round) {
	wait := afterStart
	for background.Sleep(wait) {
		again := k.once(r)
		ended := time.Now()
		if !again {
			select {
			case <-r.wake:
			case <-time.After(anyway):
			case <-background.Context().Done():
				return
			}
		}
		wait = max(between-time.Since(ended), afterStart)
	}
}

// once goes through what is missing, and says whether to come back to it soon: some of it
// came back, and some did not.
func (k *PictureKeeper) once(r *round) bool {
	all, err := k.Meta.Store.LostPictures(k.Meta.ImageDir)
	if err != nil {
		k.log().Warn("pictures: cannot tell which are missing", "error", err)
		return false
	}
	bySource, count := map[string][]store.LostPicture{}, 0
	for _, l := range all {
		if source := r.folders[l.Folder()]; source != "" {
			bySource[source] = append(bySource[source], l)
			count++
		}
	}
	if count == 0 {
		return false
	}
	k.mu.Lock()
	r.of, r.left, r.ended = count, count, map[metadata.Outcome]int{}
	k.mu.Unlock()
	k.log().Warn("pictures: files are gone; bringing them back", "from", r.name, "count", count)
	began := time.Now()
	defer background.Working("Bringing missing pictures back")()

	r.run(&metadata.Restorer{
		Enricher: &metadata.Enricher{Store: k.Meta.Store, ImageDir: k.Meta.ImageDir, Log: k.log()},
		Wait:     background.WaitWhileWatching,
		Told:     func(o metadata.Outcome) { k.told(r, o) },
	}, bySource)

	k.mu.Lock()
	defer k.mu.Unlock()
	left := r.left
	r.of, r.left = 0, 0
	k.log().Warn("pictures: brought back", "from", r.name, "same", r.ended[metadata.Same],
		"another", r.ended[metadata.Another], "found later", r.ended[metadata.Found], "gone for good", r.ended[metadata.None],
		"still missing", left, "took", time.Since(began).Round(time.Second))
	return left > 0 && left < count
}

func (k *PictureKeeper) told(r *round, o metadata.Outcome) {
	k.mu.Lock()
	defer k.mu.Unlock()
	r.ended[o]++
	if o != metadata.Found { // that one had been counted when another took its place
		r.left--
	}
}

// fromCopies puts back the hand-picked ones there is a copy of, and returns the rest.
func (k *PictureKeeper) fromCopies(r *metadata.Restorer, lost []store.LostPicture) []store.LostPicture {
	rest := lost[:0:0]
	for _, l := range lost {
		if l.Folder() != "chosen" || !k.copyOf(r, l) {
			rest = append(rest, l)
		}
	}
	return rest
}

func (k *PictureKeeper) copyOf(r *metadata.Restorer, l store.LostPicture) bool {
	for _, dir := range k.Copies {
		if dir == "" {
			continue
		}
		body, err := os.ReadFile(filepath.Join(dir, "chosen", filepath.Base(l.Path)))
		if err != nil {
			continue
		}
		if p, err := metadata.PictureOf(body); err == nil && p.Tag == l.Tag {
			return r.Put(l, p) == nil
		}
	}
	return false
}

func (k *PictureKeeper) log() *slog.Logger { return k.Meta.Log }
