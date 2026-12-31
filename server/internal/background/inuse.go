package background

import (
	"sync/atomic"
	"time"
)

// In use: whether anyone is using Lumiere, so work on the media drive can wait
// until someone is.
//
// The server runs at login and the library lives on a removable drive. Plugged
// in with nothing open, the server still walked all 7,794 of its folders every
// 45 seconds, ran scans, probed files with ffprobe, took frames with ffmpeg and
// read chapters — a busy disk and a busy CPU for an app no one had opened. The
// Director asked for the drive to cost next to nothing until Lumiere is used.
//
// Used is called for every signed-in request: the Mac app (whose change feed
// stays connected while it is open), a phone, a TV. Lumiere's health
// checks are not signed in, so the menu bar app does not count as use.
var (
	lastUse     atomic.Int64
	alwaysWorks atomic.Bool
	now         = time.Now
)

// InUseWindow is how long after the last request the server counts as in use:
// long enough to cover a film paused for dinner, short enough that a drive
// left plugged in overnight goes quiet.
const InUseWindow = 15 * time.Minute

// Used records that a client asked for something just now.
func Used() { lastUse.Store(now().UnixNano()) }

// InUse says whether drive work may run: someone used Lumiere in the last
// InUseWindow, or the owner turned resting off, and it is not paused.
func InUse() bool {
	if Paused() {
		return false
	}
	if alwaysWorks.Load() {
		return true
	}
	last := lastUse.Load()
	return last != 0 && now().Sub(time.Unix(0, last)) < InUseWindow
}

// SetAlwaysWorks is the server setting: true does drive work whenever the
// drive is there, as before.
func SetAlwaysWorks(on bool) { alwaysWorks.Store(on) }

// WaitUntilInUse blocks until InUse, checking every half minute. False if the
// server is shutting down first.
func WaitUntilInUse() bool {
	for !InUse() {
		if !Sleep(30 * time.Second) {
			return false
		}
	}
	return true
}

// Forget clears the last use, as though nothing had asked since start. For
// tests of the resting rule in other packages.
func Forget() { lastUse.Store(0) }
