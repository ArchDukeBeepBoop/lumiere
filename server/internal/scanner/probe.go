package scanner

import (
	"encoding/json"
	"strconv"
	"strings"
	"time"

	"lumiere-server/internal/tools"
)

// Probe is what a file says about itself.
type Probe struct {
	DurationSeconds float64
	Container       string
	VideoCodec      string
	AudioCodec      string
	Width, Height   int
	Bitrate         int64
	// Chapters are the file's own, start and name. See chapters.go.
	Chapters []ProbeChapter
}

// ProbeChapter is one chapter mark.
type ProbeChapter struct {
	StartSeconds float64
	Name         string
}

// FindFFprobe returns the tool's path, or empty where there is none.
//
// Empty is not an error. A scan without a probe still finds every file and files
// it correctly; it cannot say how long anything is until one is present.
func FindFFprobe() string { return tools.Find("ffprobe") }

// ProbeFile reads one file's technical details. See runProbe for its errors.
func ProbeFile(tool, path string) (Probe, error) {
	output, err := runProbe(tool, path, "-show_format", "-show_streams", "-show_chapters")
	if err != nil {
		return Probe{}, err
	}
	probe, err := parseProbe(output)
	if err == nil && probe.DurationSeconds <= 0 && probe.VideoCodec != "" {
		probe.DurationSeconds, err = measuredLength(tool, path)
	}
	return probe, err
}

// measuredLength is where the last picture of a file is, for one that does not state its
// length: a download that was cut off, or one written as it was streamed. It reads the whole
// file. Without a length there is no resuming, no percentage and no "watched".
func measuredLength(tool, path string) (float64, error) {
	out, err := runProbeFor(3*time.Minute, tool, path, "-print_format", "csv=p=0",
		"-select_streams", "v:0", "-show_entries", "packet=pts_time")
	if err != nil {
		return 0, err
	}
	last := 0.0
	for _, line := range strings.Fields(string(out)) {
		if at, err := strconv.ParseFloat(strings.Trim(line, ","), 64); err == nil && at > last {
			last = at
		}
	}
	return last, nil
}

// parseProbe is separate so the shape of ffprobe's answer can be tested against
// recorded output rather than against whatever happens to be on this disk.
func parseProbe(output []byte) (Probe, error) {
	var raw struct {
		Format struct {
			FormatName string `json:"format_name"`
			Duration   string `json:"duration"`
			BitRate    string `json:"bit_rate"`
		} `json:"format"`
		Chapters []struct {
			StartTime string            `json:"start_time"`
			Tags      map[string]string `json:"tags"`
		} `json:"chapters"`
		Streams []struct {
			CodecType string `json:"codec_type"`
			CodecName string `json:"codec_name"`
			Width     int    `json:"width"`
			Height    int    `json:"height"`
		} `json:"streams"`
	}
	if err := json.Unmarshal(output, &raw); err != nil {
		return Probe{}, err
	}

	probe := Probe{Container: NormalizeContainer(raw.Format.FormatName)}
	for _, c := range raw.Chapters {
		start, _ := strconv.ParseFloat(c.StartTime, 64)
		probe.Chapters = append(probe.Chapters, ProbeChapter{StartSeconds: start, Name: c.Tags["title"]})
	}
	probe.DurationSeconds, _ = strconv.ParseFloat(raw.Format.Duration, 64)
	probe.Bitrate, _ = strconv.ParseInt(raw.Format.BitRate, 10, 64)

	for _, stream := range raw.Streams {
		switch stream.CodecType {
		case "video":
			// The first video stream, not the largest: a file with cover art
			// carries a second "video" stream that is one still image, and
			// taking the biggest would report an album cover's dimensions.
			if probe.VideoCodec == "" {
				probe.VideoCodec = stream.CodecName
				probe.Width, probe.Height = stream.Width, stream.Height
			}
		case "audio":
			if probe.AudioCodec == "" {
				probe.AudioCodec = stream.CodecName
			}
		}
	}
	return probe, nil
}
