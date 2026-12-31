package subs

import (
	"context"
	"os"
	"path/filepath"
	"testing"
)

// regression: when ffmpeg gave up part of the way, the half it had read was lined up with the
// subtitle, and the subtitle moved to fit it.
func TestRegressionHalfTheSoundIsNotAnAnswer(t *testing.T) {
	for exit, want := range map[string]bool{"0": true, "1": false} {
		tool := filepath.Join(t.TempDir(), "ffmpeg")
		if err := os.WriteFile(tool, []byte("#!/bin/sh\nhead -c 64000 /dev/urandom\nexit "+exit+"\n"), 0o755); err != nil {
			t.Fatal(err)
		}
		if _, _, err := AudioSpeech(context.Background(), tool, "film.mkv", 0); (err == nil) != want {
			t.Errorf("ffmpeg ending with %s: %v", exit, err)
		}
	}
}
