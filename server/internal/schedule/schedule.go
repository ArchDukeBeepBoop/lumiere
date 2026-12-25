// Package schedule runs the server's background work on its own: a scan of
// the disk every few hours, and artwork for whatever has none.
//
// Both wait while anything is playing. The scan is cheap but sets off the
// naming and frame passes behind it, and neither should be the reason the
// fans come on halfway through a film.
package schedule

import (
	"log/slog"
	"lumiere-server/internal/background"
	"time"

	"lumiere-server/internal/api"
	"lumiere-server/internal/scanner"
	"lumiere-server/internal/store"
)

// Scanner is the one thing this needs from the scan button's handler.
type Scanner interface {
	StartScan() error
	Scanning() bool
}

type Keeper struct {
	Store *store.Store
	Log   *slog.Logger
	Scan  Scanner
	// Naming offers a metadata pass when there is anything to look up —
	// posters, backdrops, season art, episode stills. Nil turns it off.
	Naming func() bool
	// Photos looks for artists' pictures, when any has none. Nil turns it off.
	Photos func() bool

	wake chan struct{}
}

const (
	tick             = 5 * time.Minute
	playingFor       = 3 * time.Minute
	metaLastAutoScan = "auto_scan_at"
)

func (k *Keeper) Start() {
	k.wake = make(chan struct{}, 1)
	background.Go("keeper", func() {
		for {
			select {
			case <-time.After(tick):
			case <-background.Context().Done():
				return
			case <-k.wake:
			}
			k.runOnce(time.Now())
		}
	})
}

// Status is what Settings shows.
type Status struct {
	store.ServerSettings
	LastAutoScan string `json:",omitempty"`
	Waiting      string `json:",omitempty"`
	// Addresses the home network reaches the server at, when it is shared.
	Addresses []string `json:",omitempty"`
	// WakeAddress is the hardware address of the network the server is
	// shared on, for a TV to send wake-on-LAN to a sleeping Mac.
	WakeAddress string `json:",omitempty"`
}

func (k *Keeper) Status() Status {
	s := Status{ServerSettings: k.Store.Settings()}
	s.LastAutoScan, _ = k.Store.Meta(metaLastAutoScan)
	if s.ListensOnNetwork {
		s.Addresses = api.Addresses()
		s.WakeAddress = api.WakeAddress()
	}
	if k.Store.RecentlyPlaying(playingFor) {
		s.Waiting = "something is playing"
	}
	return s
}

func (k *Keeper) runOnce(now time.Time) {
	// Nothing is using Lumiere: no scans, no ffprobe, no ffmpeg on the drive.
	// See background.InUse.
	if !background.InUse() {
		return
	}
	if k.Store.RecentlyPlaying(playingFor) {
		return
	}
	settings := k.Store.Settings()
	k.maybeScan(settings, now)
	// Tracks for files only the scanner knows, fifty a tick — about five
	// seconds of ffprobe — until there are none left.
	if !k.Scan.Scanning() {
		if n := scanner.FillStreams(k.Store, 50); n > 0 {
			k.Log.Info("tracks read for files that had none", "count", n)
		}
	}
	// Artwork, a pass at a time until the backlog is gone, after the tracks.
	if k.Naming != nil && !k.Scan.Scanning() && k.Naming() {
		k.Log.Info("looking up artwork and details for what has none")
	}
	if k.Photos != nil {
		k.Photos()
	}
}

func (k *Keeper) maybeScan(settings store.ServerSettings, now time.Time) {
	if settings.ScanEveryHours == 0 || k.Scan.Scanning() {
		return
	}
	last, _ := k.Store.Meta(metaLastAutoScan)
	if t, err := time.Parse(time.RFC3339, last); err == nil &&
		now.Sub(t) < time.Duration(settings.ScanEveryHours)*time.Hour {
		return
	}
	k.Store.SetMeta(metaLastAutoScan, now.UTC().Format(time.RFC3339))
	if err := k.Scan.StartScan(); err != nil {
		k.Log.Info("scheduled scan: skipped", "reason", err)
		return
	}
	k.Log.Info("scheduled scan started")
}
