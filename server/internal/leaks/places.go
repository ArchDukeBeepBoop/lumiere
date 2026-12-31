package leaks

import "path/filepath"

// Places is what is kept about Lumiere on this Mac. Only the server that serves it, whose data
// is in home's own folder, looks beyond its own log: a copy started for a test must never touch
// the real one's files.
func Places(home, dataDir string) []Place {
	out := []Place{{Name: "the server's log", Files: []string{filepath.Join(dataDir, "logs", "*")}, Ours: true}}
	support := filepath.Join(home, "Library", "Application Support")
	if home == "" || dataDir != filepath.Join(support, "LumiereServer") {
		return out
	}
	library := func(parts ...string) string {
		return filepath.Join(append([]string{home, "Library"}, parts...)...)
	}
	return append(out,
		Place{Name: "Lumiere's log", Files: []string{filepath.Join(support, "Lumiere", "logs", "*")}, Ours: true},
		Place{Name: "Lumiere's settings", Files: []string{library("Preferences", "com.lumiere.*"), library("Preferences", "Lumiere*")}},
		Place{Name: "macOS's reports about Lumiere", Files: []string{
			library("Logs", "DiagnosticReports", "*umiere*"), "/Library/Logs/DiagnosticReports/*umiere*"}},
		Place{Name: "macOS's record of its windows", Files: []string{library("Saved Application State", "com.lumiere.*", "*")}},
		Place{Name: "macOS's web cache", Files: []string{
			library("Caches", "com.lumiere.*", "*"), library("Caches", "Lumiere", "*"),
			library("HTTPStorages", "com.lumiere.*", "*"), library("HTTPStorages", "Lumiere", "*")}},
	)
}
