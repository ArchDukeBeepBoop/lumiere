package wikidata

import (
	"context"
	"net/http"
	"net/http/httptest"
	"testing"
)

func TestByNameTakesOnlyOnePersonAndReadsGenders(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Write([]byte(`{"results":{"bindings":[
			{"name":{"value":"A"},"p":{"value":"wd/Q1"},"g":{"value":"http://www.wikidata.org/entity/Q6581072"}},
			{"name":{"value":"B"},"p":{"value":"wd/Q2"},"g":{"value":"http://www.wikidata.org/entity/Q6581072"}},
			{"name":{"value":"B"},"p":{"value":"wd/Q3"},"g":{"value":"http://www.wikidata.org/entity/Q6581097"}},
			{"name":{"value":"C"},"p":{"value":"wd/Q4"}}]}}`))
	}))
	defer srv.Close()
	c := NewClient()
	c.Endpoint = srv.URL
	got, err := c.ByName(context.Background(), []string{"A", "B", "C", "D"})
	if err != nil {
		t.Fatal(err)
	}
	if got["A"] != Woman || got["C"] != Unknown {
		t.Fatalf("%v", got)
	}
	if _, ok := got["B"]; ok {
		t.Fatal("two people by one name were taken as one")
	}
	if _, ok := got["D"]; ok {
		t.Fatal("no one became someone")
	}
}

func TestAFailedQueryIsAnError(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
	}))
	defer srv.Close()
	c := NewClient()
	c.Endpoint = srv.URL
	if _, err := c.ByAniList(context.Background(), []int{1}); err == nil {
		t.Fatal("no answer read as an answer")
	}
}
