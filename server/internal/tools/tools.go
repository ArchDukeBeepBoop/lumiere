// Package tools finds the two outside programs the server runs: ffprobe, which
// reads what is in a file, and ffmpeg, which takes frames and converts.
package tools

import (
	"os"
	"os/exec"
	"path/filepath"
)

// elsewhere is where a copy may be when Lumiere did not bring its own, as in
// development. launchd gives the server no PATH to speak of, so Homebrew's
// folders are named.
var elsewhere = []string{
	os.ExpandEnv("$HOME/.lumiere/media/current/bin"),
	"/Applications/Jellyfin.app/Contents/MacOS",
	"/opt/homebrew/bin",
	"/usr/local/bin",
	"/usr/local/opt/ffmpeg/bin",
	"/opt/homebrew/opt/ffmpeg/bin",
}

// Find returns the program's path, or empty where there is none.
func Find(name string) string {
	server, err := os.Executable()
	if err == nil {
		// An agent may name the server through a link.
		if real, err := filepath.EvalSymlinks(server); err == nil {
			server = real
		}
	}
	return find(name, server, exec.LookPath)
}

// find looks in the app first: its copy was tested with this server, and is
// there whatever Homebrew does. Homebrew no longer builds for Intel Macs.
func find(name, server string, lookPath func(string) (string, error)) string {
	if server != "" {
		// Lumiere.app/Contents/Resources/lumiered → Contents/Helpers/ffprobe
		if path := filepath.Join(filepath.Dir(server), "..", "Helpers", name); runs(path) {
			return path
		}
	}
	if path, err := lookPath(name); err == nil {
		return path
	}
	for _, folder := range elsewhere {
		if path := filepath.Join(folder, name); runs(path) {
			return path
		}
	}
	return ""
}

func runs(path string) bool {
	info, err := os.Stat(path)
	return err == nil && !info.IsDir() && info.Mode()&0o111 != 0
}
