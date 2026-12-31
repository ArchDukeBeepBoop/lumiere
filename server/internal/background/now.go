package background

import (
	"bytes"
	"encoding/json"
	"os"
	"slices"
	"sync"
	"time"
)

// Now is what Lumiere's menu shows of the server: which devices are watching and what the
// server is doing. Never what is being watched: a menu bar is on screen for everyone.
type Now struct {
	Watching []Viewer
	Working  []string
}

// Viewer is one device with something playing.
type Viewer struct {
	Device string
	Since  time.Time
}

type viewing struct {
	Viewer
	last time.Time
}

var (
	nowMu   sync.Mutex
	viewers = map[string]viewing{}
	working = map[string]int{}
)

// PlayingOn records a start or progress report from one device.
func PlayingOn(id, name string) {
	nowMu.Lock()
	defer nowMu.Unlock()
	at := now()
	v, known := viewers[id]
	if !known || at.Sub(v.last) >= WatchingWindow {
		v = viewing{Viewer: Viewer{Since: at.UTC().Truncate(time.Second)}}
	}
	v.Device, v.last = name, at
	viewers[id] = v
}

// StoppedOn records that a device stopped playing.
func StoppedOn(id string) {
	nowMu.Lock()
	defer nowMu.Unlock()
	delete(viewers, id)
}

// Working says what the server is doing, in words for the menu, until the function it gives
// back is called.
func Working(on string) (done func()) {
	add := func(n int) {
		nowMu.Lock()
		defer nowMu.Unlock()
		if working[on] += n; working[on] <= 0 {
			delete(working, on)
		}
	}
	add(1)
	return sync.OnceFunc(func() { add(-1) })
}

// Current is the state now, in a fixed order, so that the same state reads the same.
func Current() Now {
	nowMu.Lock()
	defer nowMu.Unlock()
	state := Now{Watching: []Viewer{}, Working: []string{}}
	for id, v := range viewers {
		if now().Sub(v.last) >= WatchingWindow {
			delete(viewers, id)
			continue
		}
		state.Watching = append(state.Watching, v.Viewer)
	}
	slices.SortFunc(state.Watching, func(a, b Viewer) int {
		if c := a.Since.Compare(b.Since); c != 0 {
			return c
		}
		return bytes.Compare([]byte(a.Device), []byte(b.Device))
	})
	for on := range working {
		state.Working = append(state.Working, on)
	}
	slices.Sort(state.Working)
	return state
}

// KeepNow writes the state to nowPath whenever it changes, and obeys the pause in pausePath.
// It keeps its own time: Sleep waits for films and pauses, which are what it has to tell.
func KeepNow(nowPath, pausePath string) {
	pauseMu.Lock()
	pauseFile, pauseLooked = pausePath, time.Time{}
	pauseMu.Unlock()
	Go("state for the menu", func() {
		var written []byte
		tick := time.NewTicker(3 * time.Second)
		defer tick.Stop()
		for {
			written = writeNow(nowPath, written)
			select {
			case <-tick.C:
			case <-ctx.Done():
				os.Remove(nowPath)
				return
			}
		}
	})
}

// writeNow writes only what differs from what was written last, and gives back what is there.
func writeNow(path string, written []byte) []byte {
	raw, err := json.Marshal(Current())
	if err != nil || bytes.Equal(raw, written) {
		return written
	}
	// Whole or not at all: the menu may be reading.
	half := path + ".new"
	if os.WriteFile(half, raw, 0o600) != nil || os.Rename(half, path) != nil {
		return written
	}
	return raw
}
