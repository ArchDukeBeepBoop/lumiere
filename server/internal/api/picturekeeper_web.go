package api

import (
	"errors"
	"sync"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
)

// fromTheWeb asks each site for its own at the same time, then remakes what is composed
// from other pictures.
func (k *PictureKeeper) fromTheWeb(r *metadata.Restorer, lost map[string][]store.LostPicture) {
	var sites sync.WaitGroup
	for name, ask := range map[string]func(*metadata.Restorer, []store.LostPicture){
		"tmdb": k.fromTMDB, "anilist": k.fromAniList, "wikimedia": k.fromWikimedia,
	} {
		if len(lost[name]) == 0 {
			continue
		}
		sites.Add(1)
		background.Go("pictures from "+name, func() {
			defer sites.Done()
			ask(r, lost[name])
		})
	}
	sites.Wait()
	k.compose(r, lost["made"])
}

func (k *PictureKeeper) fromTMDB(r *metadata.Restorer, lost []store.LostPicture) {
	lost = k.fromCopies(r, lost)
	token := k.Meta.usableKey()
	if token == "" || len(lost) == 0 {
		return
	}
	r.TMDB = metadata.NewTMDB(token)
	if k.tmdb != nil {
		r.TMDB = k.tmdb
	}
	if err := r.Run(background.Context(), lost); err != nil && !k.Meta.refused(token, err) {
		k.log().Info("pictures: TMDB's are not all back", "error", err)
	}
}

// siteFailures in a row mean the site is away, or this Mac is.
const siteFailures = 5

// fromAniList finds each picture's address by its tag, which is made from the address.
func (k *PictureKeeper) fromAniList(r *metadata.Restorer, lost []store.LostPicture) {
	urls, err := k.Meta.Store.AniListPictures()
	if err != nil {
		k.log().Warn("pictures: AniList's addresses could not be read", "error", err)
		return
	}
	at := map[string]string{}
	for _, url := range urls {
		at[artTag(url)] = url
	}
	k.oneByOne(r, lost, 200*time.Millisecond, func(l store.LostPicture) ([]byte, error) {
		if at[l.Tag] == "" {
			return nil, errNoPicture
		}
		return aniListPicture(background.Context(), at[l.Tag])
	}, func(l store.LostPicture) {
		// So that the next pass over AniList looks this season up again.
		k.Meta.Store.SetItemValue(l.Item, "season:anilist", "")
	})
}

func (k *PictureKeeper) fromWikimedia(r *metadata.Restorer, lost []store.LostPicture) {
	allowed := k.Meta.Store.Settings().ArtistPhotos
	k.oneByOne(r, lost, k.Artists.Gap, func(l store.LostPicture) ([]byte, error) {
		file := k.Meta.Store.PhotoFile(l.Item)
		if !allowed || file == "" {
			return nil, errNoPicture
		}
		return k.Artists.picture(file)
	}, nil)
}

// oneByOne fetches pictures with a pause after each. One its site no longer has is dropped;
// a site that does not answer keeps the rest for another day.
func (k *PictureKeeper) oneByOne(r *metadata.Restorer, lost []store.LostPicture, gap time.Duration,
	fetch func(store.LostPicture) ([]byte, error), dropped func(store.LostPicture)) {
	failures := 0
	for _, l := range lost {
		if failures == siteFailures || !r.Wait() {
			return
		}
		body, err := fetch(l)
		if errors.Is(err, errNoPicture) {
			if r.None(l) == nil && dropped != nil {
				dropped(l)
			}
			continue
		}
		if err == nil {
			var p metadata.Picture
			if p, err = metadata.PictureOf(body); err == nil {
				if l.Folder() != "artists" {
					p.Tag = l.Tag // AniList's go by their address, which is the same
				}
				err = r.Put(l, p)
			}
		}
		if failures++; err == nil {
			failures = 0
		} else {
			k.log().Info("pictures: one did not come", "item", l.Item, "error", err)
		}
		if !background.Sleep(gap) {
			return
		}
	}
}

// compose remakes the posters that are made of others, once those are there.
func (k *PictureKeeper) compose(r *metadata.Restorer, lost []store.LostPicture) {
	themes := false
	for _, l := range lost {
		if l.Folder() == "themes" {
			themes = true
			continue
		}
		if ours, posters := k.Containers.Store.CollectionPosters(l.Item); ours && len(posters) == 0 {
			r.None(l) // nothing in it has a poster any more
			continue
		}
		k.Containers.refreshPoster(l.Item)
	}
	if themes {
		k.Suggest.ThemeCollections(background.Context(), 0)
	}
	for _, l := range lost {
		if still, err := r.Store.StillLost(l); err != nil || still && safefs.Gone(l.Path) {
			continue
		} else if still {
			r.Told(metadata.Same)
		} else {
			r.Told(metadata.Another)
		}
	}
	k.Containers.PosterAll()
}
