package api

import (
	"errors"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/media"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// fromTheMedia takes album covers and frames out of the files again, one at a time, while
// the drive is in use and nothing plays. What is on a screen comes first: they are thousands.
func (k *PictureKeeper) fromTheMedia(r *metadata.Restorer, lost map[string][]store.LostPicture) {
	ffmpeg := media.FindFFmpeg()
	order := append(lost["covers"], lost["frames"]...)
	todo := make(map[string]store.LostPicture, len(order))
	for _, l := range order {
		todo[l.Path] = l
	}
	outOfReach := 0
	for {
		l, ok := k.next(todo, &order)
		if !ok {
			break
		}
		if !background.WaitUntilInUse() || !r.Wait() {
			return
		}
		take := media.RetakeFrame
		if l.Folder() == "covers" {
			take = media.RetakeCover
		}
		err := take(r.Store.DB, ffmpeg, l.Item, l.Path)
		switch {
		case err == nil:
			r.Told(metadata.Same)
		case errors.Is(err, media.ErrNoFrame):
			err = r.None(l)
		default:
			k.log().Info("pictures: one could not be taken", "item", l.Item, "error", err)
		}
		if outOfReach++; err == nil {
			outOfReach = 0
		}
		if outOfReach == 20 || !background.Sleep(betweenFrames) {
			return
		}
	}
	// Collections made of these can have their posters now.
	k.web.nudge()
}

// betweenFrames leaves the disk to whoever is looking for something on it.
const betweenFrames = 100 * time.Millisecond

// next is the one to take now: the latest that was asked for, else the next in order.
func (k *PictureKeeper) next(todo map[string]store.LostPicture, order *[]store.LostPicture) (store.LostPicture, bool) {
	k.mu.Lock()
	defer k.mu.Unlock()
	for len(k.wanted) > 0 {
		last := len(k.wanted) - 1
		l, ok := todo[k.wanted[last]]
		k.wanted = k.wanted[:last]
		if ok {
			delete(todo, l.Path)
			return l, true
		}
	}
	for len(*order) > 0 {
		l := (*order)[0]
		*order = (*order)[1:]
		if _, ok := todo[l.Path]; ok {
			delete(todo, l.Path)
			return l, true
		}
	}
	return store.LostPicture{}, false
}
