package wikidata

import (
	"context"
	"net/http"
	"net/http/httptest"
	"reflect"
	"strings"
	"testing"
)

func TestPhotosOnlyOfANameThatIsOneArtists(t *testing.T) {
	var asked string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		asked = r.URL.Query().Get("query")
		w.Write([]byte(`{"results":{"bindings":[
			{"name":{"value":"One"},"p":{"value":"wd/Q1"},"pic":{"value":"http://commons/wiki/Special:FilePath/B%20side.jpg"}},
			{"name":{"value":"One"},"p":{"value":"wd/Q1"},"pic":{"value":"http://commons/wiki/Special:FilePath/A%20side.jpg"}},
			{"name":{"value":"Two"},"p":{"value":"wd/Q2"},"pic":{"value":"http://commons/wiki/Special:FilePath/C.jpg"}},
			{"name":{"value":"Two"},"p":{"value":"wd/Q3"}},
			{"name":{"value":"Bare"},"p":{"value":"wd/Q4"}}]}}`))
	}))
	defer srv.Close()
	c := NewClient()
	c.Endpoint = srv.URL
	got, err := c.Photos(context.Background(), []string{"One", "Two", "Bare", `Q"uote`})
	if err != nil {
		t.Fatal(err)
	}
	if want := map[string]string{"One": "A side.jpg"}; !reflect.DeepEqual(got, want) {
		t.Errorf("got %v, want %v", got, want)
	}
	if !strings.Contains(asked, `"Q\"uote"@en`) {
		t.Errorf("a quote in a name is not escaped: %s", asked)
	}
}
