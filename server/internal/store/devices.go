package store

import (
	"fmt"
	"time"
)

// SignedInDevice is one sign-in, for Settings' device list. The id is a
// prefix of the stored hash: enough to name it, useless as a credential.
type SignedInDevice struct {
	ID       string `json:"Id"`
	Device   string `json:"Device"`
	Client   string `json:"Client"`
	LastSeen string `json:"LastSeen"`
	Current  bool   `json:"Current"`
	// Version is the one a person knows it by, "" when it has none of that kind. Built is
	// when an Android app was made.
	Version string `json:"Version,omitempty"`
	Built   string `json:"Built,omitempty"`
	// Update is "waiting", "none", or "" when it cannot be told.
	Update  string `json:"Update,omitempty"`
	Build   int    `json:"-"`
	Channel string `json:"-"`
}

// SignedInDevices lists an account's sign-ins, newest use first.
func (s *Store) SignedInDevices(accountID, currentToken string) ([]SignedInDevice, error) {
	rows, err := s.DB.Query(`SELECT token, COALESCE(device, ''), COALESCE(client, ''), COALESCE(last_seen, ''),
		COALESCE(version, ''), COALESCE(build, 0), COALESCE(channel, '')
		FROM token WHERE account_id = ? ORDER BY last_seen DESC`, accountID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	current := HashToken(currentToken)
	out := []SignedInDevice{}
	for rows.Next() {
		var hash string
		var d SignedInDevice
		if err := rows.Scan(&hash, &d.Device, &d.Client, &d.LastSeen, &d.Version, &d.Build, &d.Channel); err != nil {
			return nil, err
		}
		d.ID = hash[:16]
		d.Current = hash == current
		if t, err := time.Parse(time.RFC3339, d.LastSeen); err == nil {
			d.LastSeen = t.UTC().Format(time.RFC3339)
		}
		if minute, ok := buildInName(d.Client, d.Version); ok {
			d.Build, d.Version = max(d.Build, minute), ""
		}
		if d.Build > 0 {
			d.Built = firstBuild.Add(time.Duration(d.Build) * time.Minute).Format(time.RFC3339)
		}
		out = append(out, d)
	}
	return out, rows.Err()
}

// The Android apps number their builds by the minute since then.
var firstBuild = time.Date(2026, 1, 1, 0, 0, 0, 0, time.UTC)

// buildInName reads the build out of the names the Android apps had before they were
// called by Lumiere's version: "1.362.1173" is minute 1173 of day 362.
func buildInName(client, version string) (int, bool) {
	var day, minute int
	if n, err := fmt.Sscanf(version, "1.%d.%d", &day, &minute); client != "Lumiere Android" || err != nil || n != 2 || day < 100 || minute < 0 || minute >= 1440 {
		return 0, false
	}
	return day*1440 + minute, true
}

// NoteVersion keeps what a sign-in's device runs, written only when that changed: this is
// asked on every request. A film's own requests name no version, and change nothing.
func (s *Store) NoteVersion(sess Session, version string, build int) error {
	if version == "" || len(version) > 64 || build < 0 || (version == sess.Version && build == sess.Build) {
		return nil
	}
	_, err := s.DB.Exec(`UPDATE token SET version = ?, build = ? WHERE token = ?`, version, nullableInt(build), HashToken(sess.Token))
	return err
}

// NoteChannel keeps which of the Android apps a sign-in's device runs, known by the copy
// of itself it asks for.
func (s *Store) NoteChannel(sess Session, channel string) error {
	if channel == sess.Channel {
		return nil
	}
	_, err := s.DB.Exec(`UPDATE token SET channel = ? WHERE token = ?`, channel, HashToken(sess.Token))
	return err
}

func nullableInt(n int) any {
	if n == 0 {
		return nil
	}
	return n
}

// SignOutDevice ends one of an account's sign-ins by its id.
func (s *Store) SignOutDevice(accountID, id string) (bool, error) {
	if len(id) != 16 {
		return false, nil
	}
	res, err := s.DB.Exec(`DELETE FROM token WHERE account_id = ? AND substr(token, 1, 16) = ?`, accountID, id)
	if err != nil {
		return false, err
	}
	n, _ := res.RowsAffected()
	return n > 0, nil
}

// OtherDevice is another device of an account's that plays Lumiere. The id is a
// prefix of a hash of the one it signs in with.
type OtherDevice struct {
	ID, Name string
}

// DeviceKey is what a device is called to the others.
func DeviceKey(deviceID string) string { return HashToken(deviceID)[:16] }

// OtherDevices lists the devices of an account that run the app named client and
// were used since then, newest first, without the one that asks.
func (s *Store) OtherDevices(accountID, deviceID, client string, since time.Time) ([]OtherDevice, error) {
	rows, err := s.DB.Query(`SELECT device_id, COALESCE(device, ''), MAX(last_seen) FROM token
		WHERE account_id = ? AND client = ? AND device_id IS NOT NULL AND device_id != ? AND last_seen >= ?
		GROUP BY device_id ORDER BY 3 DESC`, accountID, client, deviceID, since.UTC().Format(time.RFC3339))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []OtherDevice
	for rows.Next() {
		var id, seen string
		var d OtherDevice
		if err := rows.Scan(&id, &d.Name, &seen); err != nil {
			return nil, err
		}
		d.ID = DeviceKey(id)
		out = append(out, d)
	}
	return out, rows.Err()
}
