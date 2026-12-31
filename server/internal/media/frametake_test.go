package media

import (
	"errors"
	"image"
	"image/color"
	"image/jpeg"
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"testing"
)

// picture writes a JPEG: a slope of greys from dark to light, or one colour where they are the same.
func picture(t *testing.T, path string, dark, light uint8) {
	t.Helper()
	img := image.NewGray(image.Rect(0, 0, 64, 36))
	for y := 0; y < 36; y++ {
		for x := 0; x < 64; x++ {
			img.SetGray(x, y, color.Gray{Y: dark + uint8(int(light-dark)*x/63)})
		}
	}
	os.MkdirAll(filepath.Dir(path), 0o755)
	file, err := os.Create(path)
	if err != nil {
		t.Fatal(err)
	}
	defer file.Close()
	if err := jpeg.Encode(file, img, nil); err != nil {
		t.Fatal(err)
	}
}

// takes stands in for ffmpeg, and keeps the moments it was asked for.
func takes(t *testing.T, at func(second float64, out string) error) *[]float64 {
	asked, before := &[]float64{}, takeAt
	takeAt = func(_, _ string, second float64, out string) error {
		*asked = append(*asked, second)
		return at(second, out)
	}
	t.Cleanup(func() { takeAt = before })
	return asked
}

// 66 of 9,894 frames in the library were black or white: a fade was at a fifth of the way.
func TestRegressionABlankMomentIsNotThePicture(t *testing.T) {
	out := filepath.Join(t.TempDir(), "frames", "a.jpg")
	for _, blank := range []uint8{0, 8, 128, 255} {
		asked := takes(t, func(second float64, out string) error {
			if second < 500 {
				picture(t, out, blank, blank)
			} else {
				picture(t, out, 20, 200)
			}
			return nil
		})
		if err := ExtractFrame("ffmpeg", "v", 1000, out); err != nil || isBlank(out) || len(*asked) != 3 {
			t.Errorf("grey %d: %v, blank %v, asked at %v", blank, err, isBlank(out), *asked)
		}
	}
	// A film that is black wherever it is looked at still has a picture, and nothing is left behind.
	takes(t, func(_ float64, out string) error { picture(t, out, 0, 0); return nil })
	if err := ExtractFrame("ffmpeg", "v", 1000, out); err != nil || !isBlank(out) {
		t.Errorf("all black: %v", err)
	}
	if left, _ := os.ReadDir(filepath.Dir(out)); len(left) != 1 {
		t.Errorf("left behind: %v", left)
	}
}

func TestAFileCutShortIsReadNearItsStart(t *testing.T) {
	out := filepath.Join(t.TempDir(), "a.jpg")
	asked := takes(t, func(second float64, out string) error {
		if second > 5 {
			return errors.New("nothing there")
		}
		picture(t, out, 20, 200)
		return nil
	})
	if err := ExtractFrame("ffmpeg", "v", 1000, out); err != nil || len(*asked) != 3 {
		t.Errorf("%v, asked at %v", err, *asked)
	}
	// One that gives nothing keeps the picture it had.
	takes(t, func(float64, string) error { return errors.New("broken") })
	if err := ExtractFrame("ffmpeg", "v", 1000, out); err == nil || isBlank(out) {
		t.Errorf("a failure: %v", err)
	}
	if _, err := os.Stat(out); err != nil {
		t.Error("the picture it had is gone")
	}
}

// A film that reads in a second had no picture for months: the disk was busy once.
func TestRegressionTooSlowOnceIsNotAFileWithoutAPicture(t *testing.T) {
	db := retakeDB(t)
	noteFailure(db, "a", "100:5", errTooSlow)
	if !failedBefore(db, "a", "100:5") {
		t.Error("tried again the same day")
	}
	setFrameValue(db, "a", "frame:failed", failureMark("100:5")+"@2026-01-01")
	if failedBefore(db, "a", "100:5") {
		t.Error("not tried again another day")
	}
	noteFailure(db, "a", "100:5", errors.New("broken"))
	if !failedBefore(db, "a", "100:5") || value(db, "a", "frame:failed") != failureMark("100:5") {
		t.Error("a broken file is left alone until it changes")
	}
}

func TestBlankFramesAreTakenAgainOnce(t *testing.T) {
	db, dir := retakeDB(t), t.TempDir()
	for id, light := range map[string]uint8{"black": 0, "fine": 200} {
		video, frame := filepath.Join(dir, id+".mkv"), filepath.Join(dir, "frames", id+".jpg")
		os.WriteFile(video, []byte("film"), 0o644)
		picture(t, frame, 0, light)
		db.Exec(`INSERT INTO item (id, type, path, is_folder, runtime_ticks) VALUES (?, 'Video', ?, 0, 10000000000)`, id, video)
		db.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES (?, 'Primary', 0, ?, 'old')`, id, frame)
	}
	// A picture picked by hand is nobody's to replace.
	picture(t, filepath.Join(dir, "chosen", "mine.jpg"), 0, 0)
	db.Exec(`INSERT INTO item (id, type, path, is_folder) VALUES ('mine', 'Video', ?, 0)`, filepath.Join(dir, "black.mkv"))
	db.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('mine', 'Primary', 0, ?, 'old')`, filepath.Join(dir, "chosen", "mine.jpg"))

	asked := takes(t, func(_ float64, out string) error { picture(t, out, 0, 0); return nil })
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	for range 3 {
		if _, err := Frames(db, "ffmpeg", dir, 100, log); err != nil {
			t.Fatal(err)
		}
	}
	if len(*asked) != len(framePositions)+len(early) {
		t.Errorf("asked %d times", len(*asked))
	}
	if value(db, "fine", "frame:looked") != "old" {
		t.Error("a good frame is looked at every time")
	}
}

// Next to black is nothing to see, even where it is not all one shade; a dim scene is a picture.
func TestNearlyBlackIsBlankAndADimSceneIsNot(t *testing.T) {
	path := filepath.Join(t.TempDir(), "a.jpg")
	picture(t, path, 0, 26)
	if !isBlank(path) {
		t.Error("nearly black was taken for a picture")
	}
	picture(t, path, 10, 70)
	if isBlank(path) {
		t.Error("a dim scene was called blank")
	}
}
