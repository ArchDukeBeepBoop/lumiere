// Package config resolves where the server listens and what it reads.
package config

import (
	"encoding/json"
	"flag"
	"os"
	"path/filepath"
)

// Config is the whole of the server's configuration. Flags only, no file: there
// is one deployment of this and it runs on one machine.
type Config struct {
	// Addr is loopback by design. The client runs on this machine, so a LAN
	// listener would be a threat model nobody asked for. See the build plan §1.
	Addr string

	// DataDir is where this server keeps its own database and image cache.
	DataDir string

	// ImageCacheMax bounds the resized-variant cache in bytes. The originals
	// are never copied, so this bounds the only thing this server writes that
	// can grow without limit.
	ImageCacheMax int64

	// BackupDir holds the daily copies — not inside DataDir, so whatever
	// empties one does not empty the other. BackupMirror is an optional second
	// folder, ideally on another disk. See store/backup.go.
	BackupDir, BackupMirror string

	// CacheDir holds the pictures — the server's
	// bulk, gigabytes where the database is megabytes — wherever the person
	// chose: the media drive, say. Empty is DataDir/cache. See cachedir.go.
	CacheDir string

	// CacheUnknown is that the choice could not be read: the pictures stay where they are.
	CacheUnknown bool

	// Witness remembers that a library existed, outside both. StartFresh is
	// the one deliberate way past a missing library. See store/witness.go.
	Witness    string
	StartFresh bool

	// FindPrivateNames looks for them and exits. See internal/leaks.
	FindPrivateNames bool

	// Refusal is where a refused start says why, for Lumiere to read:
	// under launchd the exit status is not the menu's to see. See witness.go.
	Refusal string

	// NowFile is what the server is doing, for Lumiere's menu, and PauseFile the menu's word
	// that its own work is to wait. See background.KeepNow.
	NowFile, PauseFile string

	// DebugAddr serves /debug/vars and /debug/pprof on a loopback port of its
	// own. Empty — the default — serves neither.
	DebugAddr string
}

// The files Lumiere leaves for the server in ~/Library/Preferences.
//
// Under launchd the server's arguments are fixed in its job, so what the
// person chooses in Settings cannot arrive as flags. Lumiere writes
// settingsFile and the server reads it at start; flags still override it, for
// a server started from a terminal. freshFile is Start Fresh: honoured once,
// then removed, so a restart after it is an ordinary start.
const (
	settingsFile = "com.lumiere.server.json"
	freshFile    = "com.lumiere.server.start-fresh"
)

// Settings is settingsFile's shape.
type Settings struct {
	BackupMirror string `json:"backupMirror,omitempty"`
	CacheDir     string `json:"cache,omitempty"`
}

// readSettings also says whether they could be read. The app writes the file with nothing in
// it for "nothing chosen", so one that is gone does not say that.
func readSettings(prefs string) (Settings, bool) {
	var s Settings
	raw, err := os.ReadFile(filepath.Join(prefs, settingsFile))
	if err != nil || json.Unmarshal(raw, &s) != nil {
		return Settings{}, false
	}
	return s, true
}

// Load reads the flags. Defaults are the values on the machine this was written
// for, so the binary runs correctly with no arguments.
func Load() Config {
	home, _ := os.UserHomeDir()

	var c Config
	flag.StringVar(&c.Addr, "addr", "127.0.0.1:8098",
		"address to listen on; loopback by design")
	flag.StringVar(&c.DataDir, "data",
		filepath.Join(home, "Library", "Application Support", "LumiereServer"),
		"where this server keeps its own database and caches")
	flag.Int64Var(&c.ImageCacheMax, "image-cache-max", 512<<20,
		"bytes of resized artwork to keep; originals are never copied")
	flag.StringVar(&c.BackupDir, "backups",
		filepath.Join(home, "Library", "Application Support", "LumiereServer Backups"),
		"where the daily verified copies of the database go")
	flag.StringVar(&c.BackupMirror, "backup-mirror", "",
		"a second folder for each copy, ideally on another disk; skipped when not attached")
	flag.StringVar(&c.CacheDir, "cache", "",
		"where pictures are kept; empty keeps them in the data folder")
	flag.StringVar(&c.Witness, "witness",
		filepath.Join(home, "Library", "Preferences", "com.lumiere.server.witness.json"),
		"the record that a library existed, kept apart from it")
	flag.BoolVar(&c.StartFresh, "start-fresh", false,
		"start with a new, empty library even though one existed; never the default")
	flag.StringVar(&c.DebugAddr, "debug-addr", "",
		"a loopback address for /debug/vars and /debug/pprof; off when empty")
	flag.BoolVar(&c.FindPrivateNames, "find-private-names", false,
		"say where names from private libraries turn up outside them, how many only, then exit")
	flag.Parse()
	if c.FindPrivateNames {
		return c // it only looks: a request to start afresh waits for the server
	}
	applyPreferences(&c)
	return c
}

// applyPreferences reads Lumiere's files from the witness's folder —
// ~/Library/Preferences normally, a test's own folder under -witness — for
// whatever no flag set. Beside the witness rather than at a fixed path, so a
// server run against throwaway folders never reads, or writes, the real ones.
func applyPreferences(c *Config) {
	prefs := filepath.Dir(c.Witness)
	set := map[string]bool{}
	flag.Visit(func(f *flag.Flag) { set[f.Name] = true })
	chosen, known := readSettings(prefs)
	if !set["backup-mirror"] {
		c.BackupMirror = chosen.BackupMirror
	}
	if !set["cache"] {
		c.CacheDir, c.CacheUnknown = chosen.CacheDir, !known
	}
	c.Refusal = filepath.Join(prefs, "com.lumiere.server.refused.json")
	c.NowFile = filepath.Join(prefs, "com.lumiere.server.now.json")
	c.PauseFile = filepath.Join(prefs, "com.lumiere.server.pause.json")
	if fresh := filepath.Join(prefs, freshFile); !c.StartFresh {
		if _, err := os.Stat(fresh); err == nil {
			c.StartFresh = true
			os.Remove(fresh)
		}
	}
}
