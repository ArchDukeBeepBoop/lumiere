package config

import (
	"os"
	"path/filepath"
	"testing"
)

func TestPreferencesComeFromTheWitnessFolderAndStartFreshIsUsedOnce(t *testing.T) {
	prefs := t.TempDir()
	os.WriteFile(filepath.Join(prefs, settingsFile), []byte(`{"backupMirror":"/Volumes/Drive/Backups","cache":"/Volumes/Drive/Cache"}`), 0o600)
	os.WriteFile(filepath.Join(prefs, freshFile), nil, 0o600)

	c := Config{Witness: filepath.Join(prefs, "witness.json")}
	applyPreferences(&c)
	if c.BackupMirror != "/Volumes/Drive/Backups" || c.CacheDir != "/Volumes/Drive/Cache" {
		t.Errorf("settings not read: %+v", c)
	}
	if !c.StartFresh || c.Refusal != filepath.Join(prefs, "com.lumiere.server.refused.json") {
		t.Errorf("start fresh %v, refusal %s", c.StartFresh, c.Refusal)
	}
	again := Config{Witness: c.Witness}
	applyPreferences(&again)
	if again.StartFresh {
		t.Error("Start Fresh was honoured twice")
	}
}
