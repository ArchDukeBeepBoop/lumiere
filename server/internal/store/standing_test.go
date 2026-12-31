package store

import (
	"testing"
	"time"
)

func rating(t *testing.T, s *Store, id string) float64 {
	t.Helper()
	var r float64
	if err := s.DB.QueryRow(`SELECT COALESCE(community_rating, 0) FROM item WHERE id = ?`, id).Scan(&r); err != nil {
		t.Fatal(err)
	}
	return r
}

func exec(t *testing.T, s *Store, query string, args ...any) {
	t.Helper()
	if _, err := s.DB.Exec(query, args...); err != nil {
		t.Fatal(err)
	}
}

// A rating someone has is kept; one nobody gave is filled in, and 0.0 is
// nobody's vote rather than the worst score there is.
func TestRatingsAreFilledInAndNeverReplaced(t *testing.T) {
	s := testStore(t)
	exec(t, s, `INSERT INTO item (id, type, name, community_rating) VALUES ('kept','Movie','a',8.8),('zero','Movie','b',0),('none','Movie','c',NULL)`)
	for _, id := range []string{"kept", "zero", "none"} {
		if err := s.SaveStanding(Standing{Item: id, Source: "tmdb", Trending: 1, Rating: 6.44}, time.Now()); err != nil {
			t.Fatal(err)
		}
	}
	if rating(t, s, "kept") != 8.8 || rating(t, s, "zero") != 6.4 || rating(t, s, "none") != 6.4 {
		t.Fatalf("got %v %v %v", rating(t, s, "kept"), rating(t, s, "zero"), rating(t, s, "none"))
	}
	if err := s.FillRating("none", 0); err != nil || rating(t, s, "none") != 6.4 {
		t.Fatal("no votes wiped a rating")
	}
}

func TestSeasonsShowsAndCollectionsAreRatedFromWhatTheyHold(t *testing.T) {
	s := testStore(t)
	exec(t, s, `INSERT INTO item (id, type, name, series_id, season_id, community_rating) VALUES
		('show','Series','s',NULL,NULL,0),('season','Season','1','show',NULL,NULL),
		('e1','Episode','1','show','season',8),('e2','Episode','2','show','season',9),('e3','Episode','3','show','season',0),
		('film','Movie','f',NULL,NULL,6.5),('box','BoxSet','b',NULL,NULL,NULL),('empty','BoxSet','c',NULL,NULL,NULL),
		('list','Playlist','p',NULL,NULL,NULL)`)
	exec(t, s, `INSERT INTO link (parent_id, child_id) VALUES ('box','show'),('box','film'),('list','film')`)
	if err := s.SettleRatings(); err != nil {
		t.Fatal(err)
	}
	for id, want := range map[string]float64{"season": 8.5, "show": 8.5, "box": 7.5, "empty": 0, "list": 0, "e3": 0} {
		if got := rating(t, s, id); got != want {
			t.Errorf("%s: %v, want %v", id, got, want)
		}
	}
	// Settled is settled: a second pass writes nothing, or every daily pass
	// would send every client the whole library again.
	before, _ := s.LatestChange()
	if err := s.SettleRatings(); err != nil {
		t.Fatal(err)
	}
	if now, _ := s.LatestChange(); now != before {
		t.Error("a second pass changed rows that were already right")
	}
}

// A library kept off the web is never asked about, and a pass cut short goes
// on where it stopped.
func TestStandingTargets(t *testing.T) {
	s := testStore(t)
	exec(t, s, `INSERT INTO item (id, type, name, library_id, series_id) VALUES ('open','Series','o','fOpen',NULL),
		('shut','Series','x','fShut',NULL),('none','Movie','n','fOpen',NULL),('two','Season','2','fOpen','open')`)
	exec(t, s, `INSERT INTO library_folder (view_id, folder_id) VALUES ('vOpen','fOpen'),('vShut','fShut')`)
	exec(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('open','provider:AniList','21'),('two','season:anilist','22'),
		('open','provider:Tmdb','9'),('shut','provider:Tmdb','8')`)
	s.SetMeta(MetaLookupSkipped, "vShut")
	now := time.Now()
	got, err := s.StandingTargets(now.Add(-time.Hour))
	if err != nil || len(got) != 1 || got[0].Item != "open" || len(got[0].AniList) != 2 || got[0].AniList[0] != 21 {
		t.Fatalf("targets: %+v %v", got, err)
	}
	s.SaveStanding(Standing{Item: "open", Source: "anilist"}, now)
	if got, _ = s.StandingTargets(now.Add(-time.Hour)); len(got) != 0 {
		t.Fatalf("asked again the same day: %+v", got)
	}
}

func TestFacts(t *testing.T) {
	s := testStore(t)
	exec(t, s, `INSERT INTO item (id, type, name, series_id, community_rating) VALUES ('show','Series','s',NULL,8.6),
		('fluke','Series','f',NULL,10),('film','Movie','m',NULL,7),('e1','Episode','1','show',NULL),('e2','Episode','2','show',NULL),
		('e3','Episode','3','show',NULL)`)
	exec(t, s, `INSERT INTO stream (item_id, idx, type, language, width, height, video_range_type) VALUES
		('e1',0,'Video',NULL,1920,800,'SDR'),('e2',0,'Video',NULL,1920,1080,'SDR'),('e3',0,'Video',NULL,3840,2160,'HDR'),
		('e1',1,'Audio','jpn',NULL,NULL,NULL),('e2',1,'Audio','ja',NULL,NULL,NULL),('e3',1,'Audio','und',NULL,NULL,NULL),
		('e3',2,'Audio','eng',NULL,NULL,NULL),('e1',2,'Subtitle','eng',NULL,NULL,NULL),('e2',2,'Subtitle','en-US',NULL,NULL,NULL)`)
	exec(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('show','tag','Pirate'),('film','tag','pirate')`)
	at := time.Now()
	s.SaveStanding(Standing{Item: "show", Source: "anilist", Trending: 5, Month: 100, Overall: 500_000, Rating: 8.6, Status: "RELEASING", Format: "TV"}, at)
	s.SaveStanding(Standing{Item: "fluke", Source: "anilist", Trending: 9, Month: 0, Overall: 12, Rating: 10, Status: "FINISHED", Format: "OVA"}, at)
	for _, id := range []string{"x", "y", "z"} { // an ordinary library: sevens
		exec(t, s, `INSERT INTO item (id, type, name, community_rating) VALUES (?, 'Series', ?, 7)`, id, id)
		s.SaveStanding(Standing{Item: id, Source: "anilist", Overall: 1000, Rating: 7}, at)
	}
	facts, err := s.Facts()
	if err != nil {
		t.Fatal(err)
	}
	show, fluke, film := facts.Items["show"], facts.Items["fluke"], facts.Items["film"]
	if show.Status != "airing" || fluke.Format != "OVA" || film.Format != "Film" {
		t.Errorf("words: %+v %+v %+v", show, fluke, film)
	}
	if show.Quality != "1080p" || show.HDR {
		t.Errorf("one 4K episode of three made the show 4K: %+v", show)
	}
	if len(show.Audio) != 1 || show.Audio[0] != "ja" || len(show.Subtitles) != 1 || show.Subtitles[0] != "en" {
		t.Errorf("languages: %v %v", show.Audio, show.Subtitles)
	}
	if fluke.Trending <= show.Trending || show.Month == 0 || fluke.Month != 0 {
		t.Errorf("places: %+v %+v", show, fluke)
	}
	if show.Best <= fluke.Best {
		t.Errorf("a 10 from a dozen people outranks an 8.6 from half a million: %d, %d", fluke.Best, show.Best)
	}
	if film.Best == 0 || film.Trending != 0 {
		t.Errorf("a rated film nobody counted: %+v", film)
	}
	if len(facts.Tags) != 1 || len(film.Tags) != 1 {
		t.Errorf("a tag spelled two ways is two tags: %v", facts.Tags)
	}
}

// TMDB has no past: a month is an average that starts at today.
func TestTMDBPopularityIsAveragedOverTheDaysRead(t *testing.T) {
	s := testStore(t)
	exec(t, s, `INSERT INTO item (id, type, name) VALUES ('m','Movie','m')`)
	s.SaveStanding(Standing{Item: "m", Source: "tmdb", Trending: 30}, time.Now())
	s.SaveStanding(Standing{Item: "m", Source: "tmdb", Trending: 60}, time.Now())
	var month, year float64
	s.DB.QueryRow(`SELECT month, year FROM standing WHERE item_id = 'm'`).Scan(&month, &year)
	if month != 31 || year <= 30 || year >= 31 {
		t.Fatalf("month %v, year %v", month, year)
	}
}

// regression: a 10 from a few TMDB voters was weighed by AniList's audience,
// and topped Best rated (2026-12-24).
func TestRegressionOneSitesRatingIsNotWeighedByAnothersAudience(t *testing.T) {
	s := testStore(t)
	at := time.Now()
	for id, v := range map[string][3]float64{ // here, AniList's own, its audience
		"loved": {8.5, 9, 400_000}, "fluke": {10, 7.4, 72_000}, "unscored": {10, 0, 20_000},
		"p": {7, 7, 50_000}, "q": {7, 7, 60_000}, "r": {7, 7, 70_000}} {
		exec(t, s, `INSERT INTO item (id, type, name, community_rating) VALUES (?, 'Series', ?, ?)`, id, id, v[0])
		s.SaveStanding(Standing{Item: id, Source: "anilist", Overall: v[2], Rating: v[1]}, at)
	}
	facts, err := s.Facts()
	if err != nil {
		t.Fatal(err)
	}
	best := func(id string) int { return facts.Items[id].Best }
	if best("loved") <= best("fluke") || best("loved") <= best("unscored") {
		t.Errorf("loved %d, fluke %d, unscored %d", best("loved"), best("fluke"), best("unscored"))
	}
	// Figures from before scores were kept are asked for again.
	exec(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('p','provider:AniList','1')`)
	exec(t, s, `UPDATE standing SET score = NULL WHERE item_id = 'p'`)
	if got, _ := s.StandingTargets(at.Add(-time.Hour)); len(got) != 1 {
		t.Errorf("not asked again: %v", got)
	}
}
