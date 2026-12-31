package media

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"
)

// framePositions are how far into a file a frame is taken from: a fifth of the way first, as
// the app's "Use Frame from File", past the opening and the studio cards. The others are for a
// file that is black or white there, in a fade or between two scenes.
var framePositions = []float64{0.2, 0.35, 0.5, 0.65, 0.1}

// early is for a file shorter than its header says, a download cut off part-way, and for one
// of no known length.
var early = []float64{30, 5}

// errTooSlow is a frame that did not come in time.
var errTooSlow = errors.New("the frame took too long")

// takeAt is extractAt, replaceable in tests that have no ffmpeg.
var takeAt = extractAt

// ExtractFrame writes one JPEG from a video: the first moment that shows something, or the
// first there was where none does. What was at out stays until there is another.
func ExtractFrame(ffmpeg, video string, runtimeSeconds float64, out string) error {
	part, blank := out+".new.jpg", out+".blank.jpg"
	defer os.Remove(part)
	defer os.Remove(blank)
	var last error
	hasBlank := false
	take := func(at float64) (done bool, err error) {
		os.Remove(part)
		if err := takeAt(ffmpeg, video, at, part); err != nil {
			return false, err
		}
		if info, err := os.Stat(part); err != nil || info.Size() == 0 {
			return false, fmt.Errorf("ffmpeg wrote no picture at %.0fs", at)
		}
		if !isBlank(part) {
			return true, os.Rename(part, out)
		}
		if hasBlank {
			return false, nil
		}
		hasBlank = true
		return false, os.Rename(part, blank)
	}
	if runtimeSeconds > 0 {
		for _, part := range framePositions {
			done, err := take(runtimeSeconds * part)
			if done {
				return err
			}
			if err != nil {
				last = err
				break // the others would fail the same way, thirty seconds each
			}
		}
	}
	for _, at := range early {
		done, err := take(at)
		if done {
			return err
		}
		if err != nil && !errors.Is(last, errTooSlow) {
			last = err
		}
	}
	if hasBlank {
		return os.Rename(blank, out)
	}
	return last
}

// plainColours takes away what a file says of its colours. A few say something no standard
// has, and ffmpeg refuses to scale them.
const plainColours = "setparams=color_primaries=unknown:color_trc=unknown:colorspace=unknown,"

// extractAt takes one frame, 640 wide: more than most tiles draw, and a tenth of a whole one.
// Bounded: a file on a mount that has gone away must not hold the pass.
func extractAt(ffmpeg, video string, at float64, out string) error {
	if err := os.MkdirAll(filepath.Dir(out), 0o755); err != nil {
		return err
	}
	said, err := runFrame(ffmpeg, video, at, out, "")
	if err != nil && strings.Contains(said, "Unsupported input") {
		said, err = runFrame(ffmpeg, video, at, out, plainColours)
	}
	if err != nil && !errors.Is(err, errTooSlow) {
		return fmt.Errorf("ffmpeg: %w: %s", err, said)
	}
	return err
}

func runFrame(ffmpeg, video string, at float64, out, first string) (said string, err error) {
	ctx, cancel := context.WithTimeout(context.Background(), 30*time.Second)
	defer cancel()
	output, err := exec.CommandContext(ctx, ffmpeg,
		"-v", "error", "-y",
		"-ss", fmt.Sprintf("%.2f", at),
		"-i", video,
		"-frames:v", "1",
		"-vf", first+"scale=640:-2",
		// Full-range YUV, in some older rips, is refused by the JPEG encoder without this.
		"-strict", "unofficial",
		"-q:v", "3",
		out).CombinedOutput()
	if ctx.Err() != nil {
		return "", errTooSlow
	}
	return string(output), err
}
