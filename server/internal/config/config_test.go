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

// regression: settings that could not be read said "the pictures go in the data folder", and
// the server began to move them there.
func TestRegressionUnreadableSettingsDoNotMoveThePictures(t *testing.T) {
	for text, want := range map[string]bool{"": true, "{": true, `{}`: false, `{"cache":"/Volumes/Drive/Cache"}`: false} {
		prefs := t.TempDir()
		if text != "" {
			os.WriteFile(filepath.Join(prefs, settingsFile), []byte(text), 0o600)
		}
		c := Config{Witness: filepath.Join(prefs, "witness.json")}
		applyPreferences(&c)
		if c.CacheUnknown != want {
			t.Errorf("%q: not known %v, want %v", text, c.CacheUnknown, want)
		}
	}
}
