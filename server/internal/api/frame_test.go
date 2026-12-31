package api

import (
	"os"
	"path/filepath"
	"testing"

	"lumiere-server/internal/media"
)

// fakeFFmpeg writes a picture where it is told to put the frame.
func fakeFFmpeg(t *testing.T) string {
	t.Helper()
	tool := filepath.Join(t.TempDir(), "ffmpeg")
	script := "#!/bin/sh\nfor f; do :; done\nprintf '\\377\\330\\377\\340 a frame' > \"$f\"\n"
	if err := os.WriteFile(tool, []byte(script), 0o755); err != nil {
		t.Fatal(err)
	}
	return tool
}

// regression: Use Frame from File did nothing for a title whose picture was picked by hand, or
// had been removed, and said nothing.
func TestRegressionAFrameReplacesAPickedPictureAndFillsARemovedOne(t *testing.T) {
	m := newMatched(t)
	film := filepath.Join(t.TempDir(), "film.mkv")
	os.WriteFile(film, make([]byte, 100), 0o644)
	m.do(`UPDATE item SET path = '` + film + `', runtime_ticks = 600000000 WHERE id = '` + filmID + `'`)
	tool := fakeFFmpeg(t)
	m.shows(filmID, "picked")
	if err := media.FrameFor(m.s.DB, tool, m.h.ImageDir, filmID); err != nil {
		t.Fatal(err)
	}
	m.shows(filmID, "a frame")
	// It is the picture picked now: nothing automatic takes its place.
	m.s.SetImage(filmID, "Primary", "/metadata/auto.jpg", "auto", 0)
	m.shows(filmID, "a frame")

	m.do(`DELETE FROM image`, `INSERT INTO item_value (item_id, kind, value) VALUES ('`+filmID+`', 'art:removed', 'Primary')`)
	if err := media.FrameIfBare(m.s.DB, tool, m.h.ImageDir, filmID); err != nil {
		t.Fatal(err)
	}
	if source := m.s.PictureSource(filmID, "Primary"); source != "" {
		t.Errorf("a picture taken away by hand came back from %s", source)
	}
	if _, err := os.Stat(filepath.Join(m.h.ImageDir, "frames", filmID+".jpg")); err == nil {
		t.Error("a frame was taken of it, for nothing")
	}
	if err := media.FrameFor(m.s.DB, tool, m.h.ImageDir, filmID); err != nil {
		t.Fatal(err)
	}
	m.shows(filmID, "a frame")
}
