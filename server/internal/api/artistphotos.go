package api

import (
	"context"
	"crypto/md5"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/url"
	"os"
	"path"
	"path/filepath"
	"strings"
	"sync/atomic"
	"time"

	"lumiere-server/internal/background"
	"lumiere-server/internal/safefs"
	"lumiere-server/internal/store"
	"lumiere-server/internal/wikidata"
)

// ArtistPhotos finds pictures of the artists that have none: the file's name on
// Wikidata, by the artist's own name, and the picture on Wikimedia Commons.
// Those are the two hosts it reaches. Artists only in a private library, or in
// one kept off lookups, are never asked about.
type ArtistPhotos struct {
	Store    *store.Store
	Log      *slog.Logger
	Names    *wikidata.Client
	Pictures string        // https://upload.wikimedia.org
	ImageDir func() string // asked each time: Settings can move the cache
	Gap      time.Duration // between pictures
	running  atomic.Bool
}

// NewArtistPhotos is the real one.
func NewArtistPhotos(s *store.Store, imageDir func() string, log *slog.Logger) *ArtistPhotos {
	return &ArtistPhotos{Store: s, Log: log, Names: wikidata.NewClient(), Pictures: "https://upload.wikimedia.org",
		ImageDir: imageDir, Gap: time.Second}
}

const namesAtOnce = 40

var errNoPicture = errors.New("no such picture")

// StartIfPending starts a pass when it is allowed and there is anyone to look up.
func (h *ArtistPhotos) StartIfPending() bool {
	if !h.Store.Settings().ArtistPhotos {
		return false
	}
	if list, err := h.Store.ArtistsNeedingPhotos(1, time.Now()); err != nil || len(list) == 0 {
		return false
	}
	if !h.running.CompareAndSwap(false, true) {
		return false
	}
	background.Go("artist photos", func() {
		defer h.running.Store(false)
		h.run()
	})
	return true
}

// run goes through them until none is left. A question with no answer ends the
// pass, unmarked: the keeper starts another in a few minutes.
func (h *ArtistPhotos) run() {
	looked, found := 0, 0
	defer func() { h.Log.Info("artist photos", "looked up", looked, "found", found) }()
	for h.Store.Settings().ArtistPhotos {
		list, err := h.Store.ArtistsNeedingPhotos(namesAtOnce, time.Now())
		if err != nil || len(list) == 0 {
			return
		}
		names := make([]string, len(list))
		for i, a := range list {
			names[i] = a.Name
		}
		files, err := h.Names.Photos(background.Context(), names)
		if err != nil {
			h.Log.Info("artist photos: no answer", "error", err)
			return
		}
		for _, a := range list {
			file := files[a.Name]
			if file != "" {
				err := h.take(a.ID, file)
				if err != nil && !errors.Is(err, errNoPicture) {
					h.Log.Info("artist photos: a picture did not come", "error", err)
					return
				}
				if err == nil {
					found++
				}
				if !background.Sleep(h.Gap) {
					return
				}
			}
			if err := h.Store.AskedForPhoto(a.ID, file, time.Now()); err != nil {
				h.Log.Error("artist photos: cannot note", "error", err)
				return
			}
			looked++
		}
		if !background.Sleep(h.Gap) {
			return
		}
	}
}

// take fetches one picture and gives it to the artist.
func (h *ArtistPhotos) take(id, file string) error {
	body, err := h.picture(file)
	if err != nil {
		return err
	}
	dir := filepath.Join(h.ImageDir(), "artists")
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return err
	}
	at := filepath.Join(dir, id+strings.ToLower(path.Ext(file)))
	if err := safefs.WriteFile(dir, at, body, 0o600); err != nil {
		return err
	}
	set, err := h.Store.SetFoundPhoto(id, at, contentTag(body))
	if !set {
		os.Remove(at)
	}
	return err
}

// picture is a file of Commons, at the first of its addresses that has it.
func (h *ArtistPhotos) picture(file string) (body []byte, err error) {
	err = errNoPicture
	for _, p := range commonsPaths(file) {
		if body, err = h.fetch(p); err == nil || !errors.Is(err, errNoPicture) {
			break
		}
	}
	return body, err
}

func (h *ArtistPhotos) fetch(p string) ([]byte, error) {
	ctx, cancel := context.WithTimeout(background.Context(), time.Minute)
	defer cancel()
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, h.Pictures+p, nil)
	if err != nil {
		return nil, err
	}
	req.Header.Set("User-Agent", "LumiereServer/1.0 (media server)")
	client := &http.Client{CheckRedirect: func(*http.Request, []*http.Request) error { return http.ErrUseLastResponse }}
	resp, err := client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	switch {
	case resp.StatusCode == http.StatusTooManyRequests || resp.StatusCode >= 500:
		return nil, fmt.Errorf("wikimedia: %s", resp.Status)
	case resp.StatusCode != http.StatusOK:
		return nil, errNoPicture
	}
	const most = 12 << 20
	body, err := io.ReadAll(io.LimitReader(resp.Body, most+1))
	if err != nil {
		return nil, err
	}
	if len(body) > most || !strings.HasPrefix(http.DetectContentType(body), "image/") {
		return nil, errNoPicture
	}
	return body, nil
}

// commonsPaths is where Commons keeps a photo: 500 pixels wide, then as it was
// uploaded, for one smaller than that. None for a drawing, a scan or a film.
func commonsPaths(file string) []string {
	switch strings.ToLower(path.Ext(file)) {
	case ".jpg", ".jpeg", ".png":
	default:
		return nil
	}
	name := strings.ReplaceAll(file, " ", "_")
	sum := md5.Sum([]byte(name))
	hash := hex.EncodeToString(sum[:])
	at := hash[:1] + "/" + hash[:2] + "/" + url.PathEscape(name)
	return []string{"/wikipedia/commons/thumb/" + at + "/500px-" + url.PathEscape(name), "/wikipedia/commons/" + at}
}
