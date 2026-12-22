package media

import (
	"context"
	"fmt"
	"os/exec"
	"regexp"
	"strconv"
	"time"
)

// MeasureLoudness is a track's integrated loudness in LUFS (EBU R 128), from
// one decode of the file: about a second for a song.
func MeasureLoudness(ctx context.Context, ffmpeg, path string) (float64, error) {
	ctx, cancel := context.WithTimeout(ctx, 90*time.Second)
	defer cancel()
	out, err := exec.CommandContext(ctx, ffmpeg, "-nostdin", "-hide_banner", "-threads", "1", "-vn", "-i", path,
		"-map", "0:a:0", "-af", "ebur128=framelog=quiet", "-f", "null", "-").CombinedOutput()
	if err != nil {
		return 0, fmt.Errorf("measuring loudness: %w", err)
	}
	return ParseLoudness(string(out))
}

var integrated = regexp.MustCompile(`(?m)^\s*I:\s*(-?[0-9.]+) LUFS`)

// ParseLoudness reads the level from ffmpeg's summary. -70 is what the filter
// says of silence, which has no level to match. Pure.
func ParseLoudness(output string) (float64, error) {
	found := integrated.FindAllStringSubmatch(output, -1)
	if len(found) == 0 {
		return 0, fmt.Errorf("no loudness in ffmpeg's answer")
	}
	lufs, err := strconv.ParseFloat(found[len(found)-1][1], 64)
	if err != nil {
		return 0, err
	}
	if lufs <= -70 {
		return 0, fmt.Errorf("the track is silent")
	}
	return lufs, nil
}
