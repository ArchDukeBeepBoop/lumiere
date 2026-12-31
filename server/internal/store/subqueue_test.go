package store

import (
	"strings"
	"testing"
)

func TestAQueuedSeasonSkipsEpisodesThatHaveTheLanguage(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'InuYasha', 1)`,
		`INSERT INTO item (id, type, name, series_name, series_id, season_id, path, is_folder) VALUES ('e1', 'Episode', 'One', 'InuYasha', 'show', 's1', '/m/1.mkv', 0)`,
		`INSERT INTO item (id, type, name, series_id, season_id, path, is_folder) VALUES ('e2', 'Episode', 'Two', 'show', 's1', '/m/2.mkv', 0)`,
		`INSERT INTO item (id, type, name, series_id, season_id, path, is_folder) VALUES ('e3', 'Episode', 'Three', 'show', 's2', '/m/3.mkv', 0)`,
		`INSERT INTO item (id, type, name, series_id, season_id, path, is_folder) VALUES ('e4', 'Episode', 'Unread', 'show', 's1', '/m/4.mkv', 0)`,
		`INSERT INTO stream (item_id, idx, type, language) VALUES ('e2', 3, 'Subtitle', 'eng'), ('e1', 0, 'Video', ''), ('e3', 0, 'Video', '')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	n, err := s.QueueSubtitles("show", "s1", "en")
	if err != nil || n != 1 {
		t.Fatalf("queued %d (%v), want only e1 — e2 has English, e3 is another season, e4 is not read yet", n, err)
	}
	if again, _ := s.QueueSubtitles("show", "s1", "en"); again != 0 {
		t.Errorf("queueing twice added %d", again)
	}
	next, _ := s.NextQueuedSubtitles(5)
	if len(next) != 1 || next[0].ItemID != "e1" {
		t.Fatalf("next = %+v", next)
	}
	if err := s.FinishQueuedSubtitle("e1", "en", "done", "synced +1.0 s", true); err != nil {
		t.Fatal(err)
	}
	shows, err := s.SubtitleQueueByShow(false)
	if err != nil || len(shows) != 1 || shows[0].Series != "InuYasha" || shows[0].Done != 1 {
		t.Errorf("by show = %+v (%v)", shows, err)
	}
	s.FinishQueuedSubtitle("e1", "en", "failed", "none found", false)
	if n, _ := s.RetryFailedSubtitles(); n != 1 {
		t.Errorf("retried %d, want 1", n)
	}
	s.FinishQueuedSubtitle("e1", "en", "done", "synced +1.0 s", true)
	c, err := s.SubtitleQueueStatus()
	if err != nil || c.Waiting != 0 || c.Done != 1 || c.DoneToday != 1 {
		t.Errorf("status = %+v (%v)", c, err)
	}
}

// regression: an episode the provider had nothing for used up one of the day's
// few downloads, so a run of them stopped the queue for the day with nothing fetched.
func TestRegressionOnlyADownloadCountsTowardTheDay(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO subtitle_queue (item_id, language, added_at) VALUES ('a','en','1'), ('b','en','2'), ('c','en','3')`)
	s.FinishQueuedSubtitle("a", "en", "failed", "none found", false)
	s.FinishQueuedSubtitle("b", "en", "failed", "could not save", true)
	s.FinishQueuedSubtitle("c", "en", "done", "", true)
	if c, err := s.SubtitleQueueStatus(); err != nil || c.DoneToday != 2 {
		t.Errorf("today = %+v (%v), want 2", c, err)
	}
	// Queued again the same day, what it spent is still spent.
	s.RetryFailedSubtitles()
	if c, _ := s.SubtitleQueueStatus(); c.DoneToday != 2 || c.Waiting != 2 {
		t.Errorf("after a retry = %+v, want 2 spent and 2 waiting", c)
	}
}

func TestEverythingWithoutSubtitlesIsQueuedPrivateLibrariesAside(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('tv', 'ftv'), ('secret', 'fsecret'), ('kept', 'fkept')`,
		`INSERT INTO meta (key, value) VALUES ('private_libraries', 'secret'), ('metadata_skip_libraries', 'kept')`,
		`INSERT INTO item (id, type, name, library_id, series_id, parent_index_number, index_number, path, is_folder) VALUES
			('old1', 'Episode', '', 'ftv', 'old', 1, 1, '/a', 0), ('new1', 'Episode', '', 'ftv', 'new', 1, 1, '/b', 0),
			('new2', 'Episode', '', 'ftv', 'new', 1, 2, '/c', 0), ('new3', 'Episode', '', 'ftv', 'new', 1, 3, '/d', 0),
			('has', 'Episode', '', 'ftv', 'new', 1, 4, '/e', 0), ('p1', 'Episode', '', 'fsecret', 'p', 1, 1, '/f', 0),
			('k1', 'Episode', '', 'fkept', 'k', 1, 1, '/g', 0), ('hand', 'Episode', '', 'ftv', 'zz', 1, 1, '/h', 0)`,
		`INSERT INTO item (id, type, name, library_id, series_id, path, is_folder) VALUES ('unread', 'Episode', '', 'ftv', 'new', '/i', 0)`,
		`INSERT INTO stream (item_id, idx, type, language) SELECT id, 0, 'Video', '' FROM item WHERE id <> 'unread'`,
		`INSERT INTO stream (item_id, idx, type, language) VALUES ('has', 2, 'Subtitle', 'fre')`,
		`INSERT INTO user_data (item_id, played, last_played, updated_at) VALUES
			('new1', 1, '2026-12-20', 'x'), ('old1', 0, '2025-01-01', 'x')`,
		`INSERT INTO subtitle_queue (item_id, language, added_at) VALUES ('hand', 'en', '2027')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if n, err := s.QueueMissingSubtitles("en"); err != nil || n != 4 {
		t.Fatalf("queued %d (%v), want the four open episodes with none", n, err)
	}
	next, _ := s.NextQueuedSubtitles(9)
	var got []string
	for _, q := range next {
		got = append(got, q.ItemID)
	}
	if want := "hand new2 new3 old1 new1"; strings.Join(got, " ") != want {
		t.Errorf("order %v, want %s: by hand, then the show watched last, then what was watched", got, want)
	}
	s.FinishQueuedSubtitle("new2", "en", "done", "", true)
	if n, _ := s.UnqueueMissingSubtitles(); n != 3 {
		t.Errorf("took back %d, want 3", n)
	}
	if c, _ := s.SubtitleQueueStatus(); c.Waiting != 1 || c.Done != 1 || c.Bulk != 0 {
		t.Errorf("left %+v, want the one asked for by hand", c)
	}
}
