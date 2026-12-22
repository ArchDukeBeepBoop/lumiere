package store

import (
	"reflect"
	"sort"
	"testing"
)

// A person page splits by what someone did: "Appears in" for acting, then
// Directed, Written, Produced. Each section asks for one kind of credit.
func TestPersonTypesNarrowAPersonsTitles(t *testing.T) {
	s := testStore(t)
	for _, q := range []string{
		`INSERT INTO item (id, type, name) VALUES ('film', 'Movie', 'Film'), ('show', 'Series', 'Show'),
		        ('ep', 'Episode', 'Ep'), ('other', 'Movie', 'Other')`,
		`INSERT INTO person (item_id, person_id, name, role, type) VALUES
		    ('film', 'p', 'P', 'Lead', 'Actor'),
		    ('show', 'p', 'P', 'Director', 'Director'),
		    ('ep', 'p', 'P', 'The Mayor', 'GuestStar'),
		    ('other', 'q', 'Q', 'Lead', 'Actor')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	ask := func(types ...string) []string {
		items, _, err := s.Items(Query{Recursive: true, PersonIDs: []string{"p"}, PersonTypes: types})
		if err != nil {
			t.Fatal(err)
		}
		got := ids(items)
		sort.Strings(got)
		return got
	}
	if got := ask("Actor", "GuestStar"); !reflect.DeepEqual(got, []string{"ep", "film"}) {
		t.Errorf("appears in = %v, want the film and the guest episode", got)
	}
	if got := ask("Director"); !reflect.DeepEqual(got, []string{"show"}) {
		t.Errorf("directed = %v, want the show", got)
	}
	if got := ask(); !reflect.DeepEqual(got, []string{"ep", "film", "show"}) {
		t.Errorf("no types = %v, want every credit, as before", got)
	}
}
