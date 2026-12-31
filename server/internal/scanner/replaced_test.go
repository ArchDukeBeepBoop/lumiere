package scanner

import (
	"fmt"
	"strings"
	"testing"
	"time"
)

// A file made smaller is the video it was made from, not a new one. On 29 December a show's
// 144 episodes were taken away, and 25 minutes later 143 smaller ones came: every one of them
// was new, at the top of Recently Added.

func TestRegressionASmallerCopyInTheOldOnesPlaceIsNotNew(t *testing.T) {
	for _, c := range []struct{ name, old, new string }{
		{"another container", "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E01.mp4"},
		{"another name", "Show/Season 1/Show - S01E01 1080p x264.mkv", "Show/Season 1/Show.S01E01.720p.x265.mkv"},
		{"only the number the same", "Show/Season 1/Show - S01E01 The Bridge.mkv", "Show/Season 1/small s01e01.mkv"},
		{"a folder under another name", "Show/Season 1/Show - S01E01.mkv", "Show x265/Season 1/Show.S01E01.x265.mkv"},
		{"a film", "Film (2010)/Film.2010.1080p.x264.mkv", "Film (2010)/Film.2010.720p.x265.mkv"},
		{"a clip", "Trips/Summer/Beach.mov", "Trips/Summer/Beach.mp4"},
	} {
		t.Run(c.name, func(t *testing.T) {
			t.Parallel()
			s, _, root := converting(t, c.old)
			id := ask(t, s, `SELECT id FROM item WHERE is_folder = 0`)
			change(t, s, `INSERT INTO user_data (item_id, position_ticks, updated_at) VALUES (?, 77, 'x')`, id)
			change(t, s, `INSERT INTO image (item_id, kind, path, tag) VALUES (?, 'Primary', '/art/chosen.jpg', 't')`, id)
			change(t, s, `INSERT INTO stream (item_id, idx, type, codec) VALUES (?, 0, 'Video', 'h264')`, id)
			change(t, s, `UPDATE item SET name = 'SHOW!' WHERE type = 'Series'`) // as the movie database spells it
			drop(t, root, strings.Split(c.old, "/")[0])
			put(t, root, c.new, smaller)
			scanFor(t, s, root)
			if got := ask(t, s, added, c.new); got != longAgo {
				t.Errorf("added %s, want the day the first one came", got)
			}
			if got := ask(t, s, `SELECT id || ' ' || size || ' ' || (runtime_ticks / 10000000) FROM item WHERE is_folder = 0`); got != fmt.Sprintf("%s %d 1400", id, smaller) {
				t.Errorf("the title is now %q", got)
			}
			if got := ask(t, s, `SELECT (SELECT position_ticks FROM user_data WHERE item_id = ?1) || ' ' ||
				(SELECT count(*) FROM image WHERE item_id = ?1) || ' ' || (SELECT count(*) FROM stream WHERE item_id = ?1)`, id); got != "77 1 0" {
				t.Errorf("place, picture and the old file's tracks: %s", got)
			}
		})
	}
}

func TestRegressionASmallerCopyThatComesAfterTheOldOneWentIsNotNew(t *testing.T) {
	s, _, root := converting(t, "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E02.mkv", "Other/Season 1/Other - S01E01.mkv",
		"Other/Season 1/Other - S01E02.mkv", "Other/Season 1/Other - S01E03.mkv", "Other/Season 1/Other - S01E04.mkv")
	id := ask(t, s, `SELECT id FROM item WHERE path LIKE '%Show - S01E01.mkv'`)
	change(t, s, `INSERT INTO user_data (item_id, played, updated_at) VALUES (?, 1, 'x')`, id)
	drop(t, root, "Show/Season 1/Show - S01E01.mkv")
	drop(t, root, "Show/Season 1/Show - S01E02.mkv")
	scanFor(t, s, root)
	change(t, s, `DELETE FROM item WHERE is_folder = 1 AND path LIKE '%/Show'`)
	put(t, root, "Show (x265)/Season 1/Show - S01E01.mkv", smaller)
	put(t, root, "Show (x265)/Season 1/Show - S01E02.mkv", smaller)
	scanFor(t, s, root)
	if got := ask(t, s, `SELECT max(date_created) FROM item WHERE type IN ('Episode', 'Season', 'Series')`); got != longAgo {
		t.Errorf("the show, a season or an episode is new: %s", got)
	}
	if got := ask(t, s, `SELECT id FROM item WHERE path LIKE '%Show - S01E01.mkv'`); got != id {
		t.Error("it came back as another title, so its watched mark was lost")
	}
}

func TestRegressionASmallerCopyBesideTheOldOneIsNotNew(t *testing.T) {
	s, _, root := converting(t, "Show/Season 1/Show - S01E01.mkv")
	id := ask(t, s, `SELECT id FROM item WHERE type = 'Episode'`)
	put(t, root, "Show/Season 1/Show - S01E01.mp4", smaller)
	scanFor(t, s, root)
	if got := ask(t, s, added, "S01E01.mp4"); got != longAgo {
		t.Errorf("added %s while both are there", got)
	}
	// Watched from the smaller one, and then the first is thrown away.
	change(t, s, `INSERT INTO user_data (item_id, played, play_count, updated_at) SELECT id, 1, 1, 'x' FROM item WHERE path LIKE '%S01E01.mp4'`)
	drop(t, root, "Show/Season 1/Show - S01E01.mkv")
	scanFor(t, s, root)
	if got := ask(t, s, `SELECT group_concat(i.id || ' ' || u.played) FROM item i JOIN user_data u ON u.item_id = i.id WHERE i.type = 'Episode'`); got != id+" 1" {
		t.Errorf("what is left is %q, want the first title, watched", got)
	}
}

// Whittle leaves "Beach (smaller).mp4" beside the original until somebody chooses.
func TestRegressionTheOriginalStaysItselfWhicheverIsKept(t *testing.T) {
	for _, chosen := range []string{"the original", "the smaller one"} {
		t.Run(chosen, func(t *testing.T) {
			t.Parallel()
			s, _, root := converting(t, "Trips/Summer/Beach.mov", "Trips/a.mov", "Trips/b.mov", "Trips/c.mov", "Trips/d.mov")
			id := ask(t, s, `SELECT id FROM item WHERE path LIKE '%Beach.mov'`)
			change(t, s, `INSERT INTO image (item_id, kind, path, tag) VALUES (?, 'Primary', '/art/chosen.jpg', 't')`, id)
			put(t, root, "Trips/Summer/Beach (smaller).mp4", smaller)
			scanFor(t, s, root)
			if got := ask(t, s, added, "(smaller).mp4"); got != longAgo {
				t.Errorf("the smaller one is new: %s", got)
			}
			drop(t, root, "Trips/Summer/Beach (smaller).mp4")
			if chosen == "the smaller one" {
				drop(t, root, "Trips/Summer/Beach.mov")
				put(t, root, "Trips/Summer/Beach.mp4", smaller)
			}
			scanFor(t, s, root)
			if got := ask(t, s, `SELECT group_concat(id || date_created) FROM item WHERE path LIKE '%/Beach%'`); got != id+longAgo {
				t.Errorf("left with %q, want the original's own title", got)
			}
			if got := ask(t, s, `SELECT count(*) FROM image WHERE item_id = ?`, id); got != "1" {
				t.Error("its picture is gone")
			}
		})
	}
}

// The converter was still writing when the scan came by: no length yet, so nothing to go by.
func TestRegressionAFileStillBeingWrittenIsNotNewOnceItIsWhole(t *testing.T) {
	s, probe, root := converting(t, "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E02.mkv",
		"Show/Season 1/Show - S01E03.mkv", "Show/Season 1/Show - S01E04.mkv")
	id := ask(t, s, `SELECT id FROM item WHERE path LIKE '%S01E01.mkv'`)
	change(t, s, `INSERT INTO user_data (item_id, played, updated_at) VALUES (?, 1, 'x')`, id)
	probe.says(t, `{"format":{"format_name":"matroska,webm"}}`)
	drop(t, root, "Show/Season 1/Show - S01E01.mkv")
	put(t, root, "Show/Season 1/Show - S01E01.mp4", smaller)
	scanFor(t, s, root)
	// Starred while it was being written.
	change(t, s, `INSERT INTO user_data (item_id, is_favorite, updated_at) SELECT id, 1, 'x' FROM item WHERE path LIKE '%S01E01.mp4'`)
	probe.says(t, lasting(1401))
	put(t, root, "Show/Season 1/Show - S01E01.mp4", smaller+5000)
	scanFor(t, s, root)
	if got := ask(t, s, added, "S01E01.mp4"); got != longAgo {
		t.Errorf("added %s", got)
	}
	if got := ask(t, s, `SELECT COALESCE((SELECT played || is_favorite FROM user_data u WHERE u.item_id = i.id), '') FROM item i WHERE path LIKE '%S01E01.mp4'`); got != "11" {
		t.Errorf("watched and starred are %q", got)
	}
}

func TestAReplacementUnderTheSameNameKeepsItsDay(t *testing.T) {
	s, _, root := converting(t, "Show/Season 1/Show - S01E01.mkv")
	put(t, root, "Show/Season 1/Show - S01E01.mkv", smaller)
	scanFor(t, s, root)
	if got := ask(t, s, added, "S01E01.mkv"); got != longAgo {
		t.Errorf("added %s", got)
	}
}

// What has the same name or number and another length is another video.
func TestWhatIsNewStaysNew(t *testing.T) {
	for _, c := range []struct {
		name, old, new string
		seconds        float64
	}{
		{"another length", "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E01.mp4", 900},
		{"the next episode", "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E02.mkv", 1400},
		{"another show", "Show/Season 1/01.mkv", "Other/Season 1/01.mkv", 1400},
		{"another season", "Show/Season 1/01.mkv", "Show/Season 2/01.mkv", 1400},
		{"another episode with its number", "Show/Season 1/Show - S01E01 The Bridge.mkv", "Show/Season 1/Show - S01E01 The Tower.mkv", 1400},
		{"another season's opening", "Show/Season 1/Extras/NCOP1.mkv", "Show/Season 2/Extras/NCOP1.mkv", 1400},
		{"another folder's clip", "Trips/Summer/01.mov", "Trips/Winter/01.mp4", 1400},
		{"a length nobody knows", "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E01.mp4", 0},
	} {
		t.Run(c.name, func(t *testing.T) {
			t.Parallel()
			s, probe, root := converting(t, c.old)
			probe.says(t, lasting(c.seconds))
			put(t, root, c.new, smaller)
			scanFor(t, s, root)
			if got := ask(t, s, added, c.new); got == longAgo {
				t.Error("taken for the one already here")
			}
			drop(t, root, c.old)
			scanFor(t, s, root)
			if got := ask(t, s, added, c.new); got == longAgo {
				t.Error("took the place of the one that went")
			}
		})
	}
}

// 259 pairs of episodes here have one number and one length, and are two episodes; 96 more are of
// two shows of one name. Whichever goes, the other is not it.
func TestTwoVideosThatLookAlikeStayTwo(t *testing.T) {
	for _, c := range []struct{ name, goes, stays string }{
		{"two episodes with one number", "Show/Season 1/Show - S01E01 The Bridge.mkv", "Show/Season 1/Show - S01E01 The Tower.mkv"},
		{"a show and its remake", "Show (1998)/Season 1/Show - S01E01.mkv", "Show (2019)/Season 1/Show - S01E01.mkv"},
	} {
		t.Run(c.name, func(t *testing.T) {
			t.Parallel()
			s, _, root := converting(t, c.goes, c.stays, "Else/Season 1/Else - S01E01.mkv", "Else/Season 1/Else - S01E02.mkv")
			stays := ask(t, s, `SELECT id FROM item WHERE path LIKE '%' || ?`, c.stays)
			change(t, s, `UPDATE item SET name = 'Its own name' WHERE id = ?`, stays)
			drop(t, root, c.goes)
			scanFor(t, s, root)
			if got := ask(t, s, `SELECT id || name FROM item WHERE path LIKE '%' || ?`, c.stays); got != stays+"Its own name" {
				t.Errorf("it became %q", got)
			}
			if !strings.HasPrefix(c.goes, "Show/") {
				return
			}
			// And one that comes under that number, with two that had it, is anybody's guess.
			put(t, root, "Show/Season 1/Show - S01E01 The Return.mkv", smaller)
			scanFor(t, s, root)
			if got := ask(t, s, added, "The Return.mkv"); got == longAgo {
				t.Error("a third video was taken for one of them")
			}
		})
	}
}

// A copy under a wholly other name, beside the one it was made from until that one goes.
func TestACopyWithTheSameNumberAndTitleTakesOver(t *testing.T) {
	s, _, root := converting(t, "Show/Season 1/Show - S01E01 The Bridge.mkv")
	id := ask(t, s, `SELECT id FROM item WHERE type = 'Episode'`)
	put(t, root, "Show/Season 1/small s01e01.mkv", smaller)
	scanFor(t, s, root)
	change(t, s, `UPDATE item SET name = 'The Bridge' WHERE type = 'Episode'`) // as both are named, by their number
	drop(t, root, "Show/Season 1/Show - S01E01 The Bridge.mkv")
	scanFor(t, s, root)
	if got := ask(t, s, `SELECT group_concat(id || date_created) FROM item WHERE type = 'Episode'`); got != id+longAgo {
		t.Errorf("left with %q", got)
	}
}

// A month later it is somebody getting it again.
func TestAFileLongGoneIsForgotten(t *testing.T) {
	s, _, root := converting(t, "Show/Season 1/Show - S01E01.mkv", "Show/Season 1/Show - S01E02.mkv", "Show/Season 1/Show - S01E03.mkv", "Show/Season 1/Show - S01E04.mkv")
	drop(t, root, "Show/Season 1/Show - S01E01.mkv")
	scanFor(t, s, root)
	change(t, s, `UPDATE gone_file SET gone_at = ?`, time.Now().AddDate(0, 0, -31).UTC().Format(time.RFC3339))
	put(t, root, "Show/Season 1/Show - S01E01.mp4", smaller)
	scanFor(t, s, root)
	if got := ask(t, s, added, "S01E01.mp4"); got == longAgo {
		t.Error("still taken for the one that went a month ago")
	}
}

// The title keeps its id, which was made from the first file's name. Another video that comes
// under that name was left out of the library, without a word.
func TestRegressionAVideoUnderTheFirstNameIsStillAdded(t *testing.T) {
	s, probe, root := converting(t, "Show/Season 1/Show - S01E01.mkv")
	drop(t, root, "Show/Season 1/Show - S01E01.mkv")
	put(t, root, "Show/Season 1/Show - S01E01.mp4", smaller)
	scanFor(t, s, root)
	probe.says(t, lasting(700))
	put(t, root, "Show/Season 1/Show - S01E01.mkv", smaller+9)
	scanFor(t, s, root)
	if got := ask(t, s, `SELECT count(*) FROM item WHERE type = 'Episode'`); got != "2" {
		t.Errorf("%s files in the library, want both", got)
	}
}

// A show's folder is written to whenever a file in it is replaced.
func TestRegressionAShowIsAsOldAsItsFirstEpisode(t *testing.T) {
	s, _, root := converting(t, "Show/Show - S01E01.mkv")
	change(t, s, `UPDATE item SET date_created = '2026-12-29T23:00:00Z' WHERE type IN ('Series', 'Season')`)
	scanFor(t, s, root)
	if got := ask(t, s, `SELECT max(date_created) FROM item`); got != longAgo {
		t.Errorf("dated %s", got)
	}
}
