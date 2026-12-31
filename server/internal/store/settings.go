package store

import (
	"database/sql"
	"encoding/json"
	"lumiere-server/internal/background"
	"time"
)

// ServerSettings are the choices that belong to the server rather than to one
// client: when something counts as watched, how long Continue Watching holds
// on to it, and when the heavy background work is allowed to run. Kept as one
// JSON value in meta, read fresh each time — they change from Settings while
// the server runs, and a stale copy would make the switch look broken.
type ServerSettings struct {
	// WatchedPercent is how far into a file it counts as watched. Jellyfin and
	// Plex both use 90, which is also where the credits start on most things.
	WatchedPercent int
	// ResumeWeeks is how long a started file stays on Continue Watching after
	// it was last played. Zero keeps it until it is finished.
	ResumeWeeks int
	// ScanEveryHours looks at the disk on its own this often. Zero is never.
	ScanEveryHours int
	// AlwaysWorks does scans, frames, chapters and subtitles whenever the
	// drive is there. Off — the default — the drive is left alone until a
	// Lumiere app is used. See background.InUse.
	AlwaysWorks bool
	// ListensOnNetwork serves the library to the home network as well as to
	// this Mac — how a phone or TV reaches it. Off unless turned on.
	ListensOnNetwork bool
	// BlockedAddresses are home-network devices refused outright, before
	// sign-in — a device that should never see even the server's name.
	BlockedAddresses []string
	// AutoCollections makes a collection of every film series with two or
	// more films here, room by room, daily. See api.AutoCollections.
	AutoCollections bool
	// ArtistPhotos looks for pictures of the artists that have none, by name,
	// on Wikidata and Wikimedia Commons. See api.ArtistPhotos.
	ArtistPhotos bool
}

const metaServerSettings = "server_settings"

// DefaultServerSettings is what an untouched server does: the behaviour it
// had before any of this was a setting, plus a scan every few hours.
func DefaultServerSettings() ServerSettings {
	return ServerSettings{
		WatchedPercent: 90, ScanEveryHours: 6, AutoCollections: true, ArtistPhotos: true,
	}
}

// ReadSettings reads them, filling anything missing or out of range with the
// default rather than failing — a typo in one field must not stop the server.
func (s *Store) ReadSettings() (ServerSettings, error) {
	out := DefaultServerSettings()
	raw, err := s.Meta(metaServerSettings)
	if err != nil {
		return out, err
	}
	if raw != "" {
		json.Unmarshal([]byte(raw), &out)
	}
	out = out.clamped()
	s.settings.Store(&out)
	return out, nil
}

// Settings is ReadSettings for what only follows them. Where they can't be read the last ones
// read stand; before any were, nothing is done that someone may have turned off.
func (s *Store) Settings() ServerSettings {
	v, err := s.ReadSettings()
	if err == nil {
		return v
	}
	if last := s.settings.Load(); last != nil {
		return *last
	}
	v.AutoCollections, v.ArtistPhotos = false, false
	return v
}

func (s *Store) SetSettings(v ServerSettings) (ServerSettings, error) {
	v = v.clamped()
	raw, _ := json.Marshal(v)
	background.SetAlwaysWorks(v.AlwaysWorks)
	return v, s.SetMeta(metaServerSettings, string(raw))
}

func (v ServerSettings) clamped() ServerSettings {
	d := DefaultServerSettings()
	if v.WatchedPercent < 50 || v.WatchedPercent > 100 {
		v.WatchedPercent = d.WatchedPercent
	}
	if v.ResumeWeeks < 0 {
		v.ResumeWeeks = 0
	}
	if v.ScanEveryHours < 0 {
		v.ScanEveryHours = 0
	}
	return v
}

// RecentlyPlaying says whether any player has reported in the last few
// minutes. Background work waits it out: decoding a whole file for previews
// while a film plays is exactly the fan noise the thermal rule is about.
func (s *Store) RecentlyPlaying(within time.Duration) bool {
	since := time.Now().UTC().Add(-within).Format(time.RFC3339Nano)
	var n int
	err := s.DB.QueryRow(`SELECT count(*) FROM user_data WHERE source = 'local' AND updated_at > ?`, since).Scan(&n)
	return n > 0 || err != nil // not known: the work can wait
}

// FinishIfWatched marks an item watched when a stop lands past
// WatchedPercent of it, as Jellyfin and Plex do. The client marks at the
// credits itself; this covers a player that stops short of them, or a
// client that does not mark at all. Reports whether it marked anything.
func (s *Store) FinishIfWatched(itemID string, positionTicks int64) (bool, error) {
	var runtime int64
	var played int
	err := s.DB.QueryRow(`SELECT COALESCE(i.runtime_ticks, 0), COALESCE(u.played, 0)
		FROM item i LEFT JOIN user_data u ON u.item_id = i.id
		WHERE i.id = ? AND i.is_folder = 0 AND i.extra_type IS NULL`, itemID).Scan(&runtime, &played)
	if err != nil && err != sql.ErrNoRows {
		return false, err
	}
	if runtime <= 0 || played == 1 || positionTicks*100 < runtime*int64(s.Settings().WatchedPercent) {
		return false, nil
	}
	err = s.SetPlayed(itemID, true)
	return err == nil, err
}
