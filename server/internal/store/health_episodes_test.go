package store

import (
	"fmt"
	"testing"
)

// regression: 219 episodes were there in two releases, 75 GB, and Library Health said nothing:
// it looked for the same file twice, and these are different files (2026-12-28).
func TestRegressionAnEpisodeInTwoReleasesIsFound(t *testing.T) {
	s := testStore(t)
	must(t, s, `INSERT INTO library_folder (view_id, folder_id) VALUES ('v-tv', 'f-tv')`)
	must(t, s, `INSERT INTO item (id, type, name, is_folder, library_id) VALUES ('hall', 'Series', 'Marble Hall', 1, 'f-tv'), ('lamp', 'Series', 'Lamplight', 1, 'f-tv')`)
	minute := int64(60 * 10_000_000)
	add := func(id, show string, season any, number int, name string, ticks, size int64) {
		must(t, s, fmt.Sprintf(`INSERT INTO item (id, type, name, is_folder, series_id, parent_index_number, index_number, runtime_ticks, size, path)
			VALUES ('%s', 'Episode', '%s', 0, '%s', %v, %d, %d, %d, '/tv/%s/%s.mkv')`, id, name, show, season, number, ticks, size, id[:1], id))
	}
	add("z-small", "hall", 1, 1, "Pilot", 24*minute, 300)
	add("b-large", "hall", 1, 1, "Pilot", 24*minute+minute/3, 1400)
	add("a-other", "hall", 1, 1, "A Short", 3*minute, 40)            // a short under the same number
	add("c-alone", "hall", 2, 1, "Return", 24*minute, 310)           // the same number, another season
	add("d-one", "lamp", "NULL", 4, "Wick", 24*minute, 500)          // no season, twice
	add("d-two", "lamp", "NULL", 4, "Wick", 24*minute+minute/9, 600) //
	add("e-same", "lamp", 1, 1, "Oil", 24*minute, 700)               // the same file twice: DuplicateCopies has it
	add("f-same", "lamp", 1, 1, "Oil", 24*minute, 700)
	must(t, s, `INSERT INTO stream (item_id, idx, type, codec, height, language, channels, video_range_type) VALUES
		('b-large', 0, 'Video', 'hevc', 1080, NULL, NULL, 'HDR10'), ('b-large', 1, 'Audio', 'flac', NULL, 'jpn', 2, NULL),
		('b-large', 2, 'Subtitle', 'ass', NULL, 'eng', NULL, NULL), ('b-large', 3, 'Subtitle', 'ass', NULL, 'eng', NULL, NULL),
		('b-large', 4, 'Video', 'mjpeg', 600, NULL, NULL, NULL)`)

	found := ask(t, s, "DuplicateEpisodes", mainRoom)
	if len(found.Samples) != 2 || found.Samples[0].Name != "Lamplight — E04 Wick" || found.Samples[1].Name != "Marble Hall — S01E01 Pilot" {
		t.Fatalf("found %+v", found.Samples)
	}
	pilot := found.Samples[1]
	if len(pilot.Parts) != 2 || pilot.Parts[0].ID != "b-large" || pilot.ID != "b-large" || pilot.Library != "v-tv" {
		t.Fatalf("the larger comes first: %+v", pilot)
	}
	file := pilot.Parts[0].File
	if file == nil || file.Height != 1080 || file.Codec != "hevc" || file.Range != "HDR10" || file.Folder != "/tv/b" || file.Size != 1400 ||
		len(file.Audio) != 1 || file.Audio[0] != (CopyTrack{"jpn", 2}) || len(file.Subtitles) != 1 {
		t.Errorf("what tells them apart: %+v", file)
	}
	if same := ask(t, s, "DuplicateCopies", mainRoom); len(same.Samples) != 1 || same.Samples[0].Parts[1].File == nil {
		t.Errorf("the same file twice: %+v", same.Samples)
	}
	// Ignored, it stays so when the other release turns out the larger.
	if err := s.DismissHealth("DuplicateEpisodes", pilot.ID); err != nil {
		t.Fatal(err)
	}
	must(t, s, `UPDATE item SET size = 9000 WHERE id = 'z-small'`)
	if left := ask(t, s, "DuplicateEpisodes", mainRoom); len(left.Samples) != 1 {
		t.Errorf("an ignored one came back: %+v", left.Samples)
	}
}
