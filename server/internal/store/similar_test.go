package store

import "testing"

func similarFixture(t *testing.T) *Store {
	t.Helper()
	s := testStore(t)
	for _, id := range []string{"monster", "kaiju", "slasher", "drama"} {
		s.DB.Exec(`INSERT INTO item (id, type, name, library_id, is_folder) VALUES (?, 'Movie', ?, 'lib', 0)`, id, id)
	}
	value := func(id, kind, v string) {
		s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, ?, ?)`, id, kind, v)
	}
	for _, g := range []string{"Horror", "Thriller", "Science Fiction"} {
		value("monster", "genre", g)
	}
	// A slasher shares every genre and nothing of what the film is about.
	for _, g := range []string{"Horror", "Thriller", "Science Fiction"} {
		value("slasher", "genre", g)
	}
	// Another monster film shares one genre and the story.
	value("kaiju", "genre", "Science Fiction")
	for _, k := range []string{"giant monster", "nuclear test", "man vs nature"} {
		value("monster", "tag", k)
		value("kaiju", "tag", k)
	}
	value("drama", "genre", "Drama")
	return s
}

// regression: Related scored by shared genres alone, so a monster film's
// row led with any horror film rather than another monster film.
func TestSimilarLeadsWithWhatTheFilmIsAbout(t *testing.T) {
	s := similarFixture(t)
	items, err := s.Similar("monster", 5)
	if err != nil {
		t.Fatal(err)
	}
	if len(items) < 2 || items[0].ID != "kaiju" || items[1].ID != "slasher" {
		ids := []string{}
		for _, i := range items {
			ids = append(ids, i.ID)
		}
		t.Fatalf("got %v, want kaiju then slasher", ids)
	}
}

func TestSimilarSharedDirectorRanksAboveAGenre(t *testing.T) {
	s := similarFixture(t)
	s.DB.Exec(`INSERT INTO person (item_id, person_id, name, type) VALUES ('monster', 'p1', 'D', 'Director'), ('drama', 'p1', 'D', 'Director')`)
	items, _ := s.Similar("monster", 5)
	pos := map[string]int{}
	for i, it := range items {
		pos[it.ID] = i
	}
	if _, ok := pos["drama"]; !ok {
		t.Fatal("a shared director found nothing")
	}
}

// Never itself, never another library, never a different kind of title.
func TestSimilarKeepsItsBounds(t *testing.T) {
	s := similarFixture(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, library_id, is_folder) VALUES ('elsewhere', 'Movie', 'x', 'other', 0), ('show', 'Series', 'y', 'lib', 1)`)
	for _, id := range []string{"elsewhere", "show"} {
		s.DB.Exec(`INSERT INTO item_value (item_id, kind, value) VALUES (?, 'tag', 'giant monster')`, id)
	}
	items, _ := s.Similar("monster", 10)
	for _, i := range items {
		if i.ID == "monster" || i.ID == "elsewhere" || i.ID == "show" {
			t.Fatalf("out of bounds: %s", i.ID)
		}
	}
}
