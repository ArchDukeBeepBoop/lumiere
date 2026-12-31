package store

import (
	"slices"
	"testing"
)

// A library's folder never has the library's own id. A test that gives them one proves nothing.
func shelfStore(t *testing.T) *Store {
	s := testStore(t)
	exec(t, s, `INSERT INTO library_folder (view_id, folder_id) VALUES ('view','folder'),('other view','other folder')`)
	exec(t, s, `INSERT INTO item (id, library_id, type, name, sort_name, premiere_date, production_year, community_rating, runtime_ticks, date_created) VALUES
		('short','folder','Movie','Short','short','1999-02-01T00:00:00Z',2001,6,12000000000,'2026-01-01'),
		('long','folder','Movie','Long','long','2004-11-05T00:00:00Z',2004,8,90000000000,'2026-03-01'),
		('undated','folder','Movie','Undated','an undated one',NULL,2004,NULL,60000000000,'2026-02-01'),
		('show','folder','Series','Show','show','2010-07-01T00:00:00Z',2010,9,NULL,'2025-01-01'),
		('elsewhere','other folder','Movie','Elsewhere','elsewhere',NULL,2004,9,60000000000,'2026-04-01')`)
	exec(t, s, `INSERT INTO item (id, library_id, type, name, series_id, parent_index_number, missing) VALUES
		('e0','folder','Episode','0','show',0,NULL),('e1','folder','Episode','1','show',1,NULL),('e2','folder','Episode','2','show',1,'cut')`)
	exec(t, s, `INSERT INTO user_data (item_id, played, position_ticks, is_favorite, last_played, updated_at) VALUES
		('long',1,0,1,'2026-05-01',''),('e1',1,0,0,'2026-06-01',''),('undated',0,5,0,NULL,'')`)
	exec(t, s, `INSERT INTO item_value (item_id, kind, value) VALUES ('short','genre','Drama'),('short','genre','Comedy'),('long','genre','Drama'),
		('elsewhere','genre','Western'),('long','studio','Lantern Works')`)
	return s
}

func shelf(t *testing.T, s *Store) []*ShelfTitle {
	t.Helper()
	facts, err := s.Facts()
	if err != nil {
		t.Fatal(err)
	}
	titles, err := s.Shelf("view", facts)
	if err != nil {
		t.Fatal(err)
	}
	return titles
}

func TestAShelfIsNarrowedAsTheMacNarrowsIt(t *testing.T) {
	titles := shelf(t, shelfStore(t))
	for name, c := range map[string]struct {
		by   ShelfFilter
		want []string
	}{
		"everything in the library, and nothing of another": {ShelfFilter{}, []string{"long", "short", "show", "undated"}},
		"two genres are both":                               {ShelfFilter{Genres: []string{"drama", "Comedy"}}, []string{"short"}},
		"two years are either":                              {ShelfFilter{Years: []string{"1999", "2004"}}, []string{"long", "short", "undated"}},
		"a quarter of the year":                             {ShelfFilter{Quarters: []string{"4"}}, []string{"long"}},
		"watched":                                           {ShelfFilter{Watch: "watched"}, []string{"long"}},
		"started, a show by its episodes":                   {ShelfFilter{Watch: "started"}, []string{"show", "undated"}},
		"unwatched":                                         {ShelfFilter{Watch: "unwatched"}, []string{"short", "show", "undated"}},
		"rated 8 and over":                                  {ShelfFilter{MinRating: 8}, []string{"long", "show"}},
		"under half an hour":                                {ShelfFilter{Length: "short"}, []string{"short"}},
		"over two hours":                                    {ShelfFilter{Length: "epic"}, []string{"long"}},
		"favourites":                                        {ShelfFilter{Favourites: true}, []string{"long"}},
		"not all there, a show by its episodes":             {ShelfFilter{Incomplete: true}, []string{"show"}},
		"from a letter":                                     {ShelfFilter{NameFrom: "Sh"}, []string{"short", "show"}},
		"a studio":                                          {ShelfFilter{Studios: []string{"Lantern Works"}}, []string{"long"}},
	} {
		var got []string
		for _, one := range titles {
			if c.by.Keeps(one) {
				got = append(got, one.ID)
			}
		}
		if slices.Sort(got); !slices.Equal(got, c.want) {
			t.Errorf("%s: %v, want %v", name, got, c.want)
		}
	}
}

func TestAShelfIsOrderedWithWhatIsNotKnownLast(t *testing.T) {
	s := shelfStore(t)
	for by, want := range map[string][]string{
		"name": {"undated", "long", "short", "show"}, "added": {"long", "undated", "short", "show"},
		"released": {"show", "long", "undated", "short"}, "rated": {"show", "long", "short", "undated"},
		"watched": {"show", "long", "undated", "short"}, "longest": {"long", "undated", "short", "show"},
	} {
		titles, got := shelf(t, s), []string{}
		Arrange(titles, ShelfOrder(by))
		for _, one := range titles {
			got = append(got, one.ID)
		}
		if !slices.Equal(got, want) {
			t.Errorf("by %s: %v, want %v", by, got, want)
		}
	}
}

func TestAShelfOffersOnlyWhatItHolds(t *testing.T) {
	choices := ShelfChoices(shelf(t, shelfStore(t)))
	if g := choices["Genres"]; len(g) != 2 || g[0] != (Choice{"Drama", 2}) {
		t.Errorf("genres: %v", g)
	}
	if y := choices["Years"]; len(y) != 3 || y[0].Value != "2010" || y[2].Value != "1999" {
		t.Errorf("years, by when it came out: %v", y)
	}
}

// Regression: a show of two with a special said "1 of 3 watched".
func TestRegressionAShowsCardLeavesItsSpecialsOut(t *testing.T) {
	show, err := shelfStore(t).ItemByID("show")
	if err != nil || show.Episodes == nil || *show.Episodes != 2 || *show.EpisodesWatched != 1 {
		t.Errorf("episodes %v, watched %v, %v", show.Episodes, show.EpisodesWatched, err)
	}
}
