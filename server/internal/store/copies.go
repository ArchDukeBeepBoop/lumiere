package store

import (
	"fmt"
	"path/filepath"
	"slices"
)

// CopyDetails is what someone needs to choose between two files of the same thing.
type CopyDetails struct {
	Folder, File string
	Size         int64
	Seconds      int64
	Height       int
	Codec, Range string
	BitRate      int64
	Audio        []CopyTrack
	Subtitles    []string // each language once
	Added        string
}

// CopyTrack is one soundtrack.
type CopyTrack struct {
	Language string
	Channels int
}

type copyOf struct {
	CopyDetails
	path, name, library string
	year, subtitles     int
}

// part is the copy as the report gives it. The line is for apps that draw no comparison.
func (c copyOf) part(id string) HealthPart {
	return HealthPart{ID: id, Name: describeCopy(c.path, c.Size, c.Height, c.Codec, c.Range, len(c.Audio), c.subtitles), File: &c.CopyDetails}
}

// copyDetails reads these files' rows and tracks, and no others: joined to the whole library,
// SQLite planned the films' alone at 22 seconds.
func (s *Store) copyDetails(ids []string) (map[string]copyOf, error) {
	out := make(map[string]copyOf, len(ids))
	for batch := range slices.Chunk(ids, 500) {
		if err := s.readCopies(batch, out); err != nil {
			return nil, err
		}
	}
	return out, nil
}

func (s *Store) readCopies(ids []string, out map[string]copyOf) error {
	args := make([]any, len(ids))
	for i, id := range ids {
		args[i] = id
	}
	rows, err := s.DB.Query(`SELECT id, name, COALESCE(production_year, 0), COALESCE(library_id, ''), COALESCE(path, ''),
			COALESCE(size, 0), COALESCE(runtime_ticks, 0) / 10000000, COALESCE(total_bitrate, 0), COALESCE(date_created, '')
		FROM item WHERE id IN (`+placeholders(len(ids))+`)`, args...)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		c := copyOf{CopyDetails: CopyDetails{Audio: []CopyTrack{}, Subtitles: []string{}}}
		if err := rows.Scan(&id, &c.name, &c.year, &c.library, &c.path, &c.Size, &c.Seconds, &c.BitRate, &c.Added); err != nil {
			return err
		}
		c.Folder, c.File = filepath.Dir(c.path), filepath.Base(c.path)
		out[id] = c
	}
	if err := rows.Err(); err != nil {
		return err
	}
	tracks, err := s.DB.Query(`SELECT item_id, type, COALESCE(codec, ''), COALESCE(video_range_type, ''),
			COALESCE(height, 0), COALESCE(language, ''), COALESCE(channels, 0)
		FROM stream WHERE type IN ('Video', 'Audio', 'Subtitle') AND item_id IN (`+placeholders(len(ids))+`)
		ORDER BY item_id, idx`, args...)
	if err != nil {
		return err
	}
	defer tracks.Close()
	for tracks.Next() {
		var id, kind, codec, dynamic, language string
		var height, channels int
		if err := tracks.Scan(&id, &kind, &codec, &dynamic, &height, &language, &channels); err != nil {
			return err
		}
		c, known := out[id]
		if !known {
			continue
		}
		switch kind {
		case "Video": // the first is the film; a later one is usually a cover
			if c.Codec == "" {
				c.Height, c.Codec, c.Range = height, codec, dynamic
			}
		case "Audio":
			c.Audio = append(c.Audio, CopyTrack{language, channels})
		default:
			c.subtitles++
			if !slices.Contains(c.Subtitles, language) {
				c.Subtitles = append(c.Subtitles, language)
			}
		}
		out[id] = c
	}
	return tracks.Err()
}

// describeCopy is "2160p HEVC HDR10 · 18.2 GB · 3 audio · 12 subtitles — file.mkv".
func describeCopy(path string, size int64, height int, codec, rng string, audio, subs int) string {
	out := ""
	if height > 0 {
		out = fmt.Sprintf("%dp", height)
	}
	if codec != "" {
		out += " " + codecName(codec)
	}
	if rng != "" && rng != "SDR" {
		out += " " + rng
	}
	if size > 0 {
		out += fmt.Sprintf(" · %.1f GB", float64(size)/1e9)
	}
	return out + fmt.Sprintf(" · %d audio · %d subtitles — %s", audio, subs, filepath.Base(path))
}

func codecName(c string) string {
	switch c {
	case "hevc", "h265":
		return "HEVC"
	case "h264", "avc":
		return "H.264"
	case "av1":
		return "AV1"
	}
	return c
}
