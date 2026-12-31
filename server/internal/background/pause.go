package background

import (
	"encoding/json"
	"os"
	"sync"
	"time"
)

// Paused: the person asked, from Lumiere's menu, for the server's own work to stop for a
// while. Said in a file, as everything else between the two is (config.applyPreferences), so
// that no web page and no device on the network can ask for it.

// LongestPause bounds what the file may ask for: a pause forgotten ends by itself.
const LongestPause = 24 * time.Hour

// pauseRecheck spares a pass that looks between every two files.
const pauseRecheck = 2 * time.Second

var (
	pauseMu     sync.Mutex
	pauseFile   string
	pauseUntil  time.Time
	pauseLooked time.Time
)

// PausedUntil is when the pause ends, or the zero time when there is none.
func PausedUntil() time.Time {
	pauseMu.Lock()
	defer pauseMu.Unlock()
	if pauseFile == "" {
		return time.Time{}
	}
	at := now()
	if since := at.Sub(pauseLooked); since < 0 || since >= pauseRecheck {
		pauseUntil, pauseLooked = readPause(pauseFile), at
	}
	if !pauseUntil.After(at) || pauseUntil.Sub(at) > LongestPause+time.Minute {
		return time.Time{}
	}
	return pauseUntil
}

// Paused says whether the server's own work is to wait.
func Paused() bool { return !PausedUntil().IsZero() }

// readPause gives the zero time for a file that is missing or makes no sense: work goes on.
func readPause(path string) time.Time {
	raw, err := os.ReadFile(path)
	if err != nil {
		return time.Time{}
	}
	var asked struct{ Until time.Time }
	if json.Unmarshal(raw, &asked) != nil {
		return time.Time{}
	}
	return asked.Until
}
