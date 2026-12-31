package api

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

// regression: a picture over the limit was cut off there and kept, half of it grey.
func TestRegressionAPictureThatIsTooLargeIsRefusedNotCut(t *testing.T) {
	if body, err := readWhole(strings.NewReader("12345"), 5); err != nil || string(body) != "12345" {
		t.Errorf("just as large as allowed: %q %v", body, err)
	}
	if body, err := readWhole(strings.NewReader("123456"), 5); !errors.Is(err, errTooLarge) || len(body) != 0 {
		t.Errorf("one more: %q %v", body, err)
	}
	m := newMatched(t)
	r := httptest.NewRequest("POST", "/x", strings.NewReader(aJPEG(strings.Repeat("x", mostPicture*4/3+8))))
	r.SetPathValue("id", filmID)
	r.SetPathValue("kind", "Primary")
	w := httptest.NewRecorder()
	ArtworkHandler{Store: m.s, ImageDir: m.h.ImageDir, Log: m.h.Log}.Upload(w, r)
	if w.Code != http.StatusRequestEntityTooLarge {
		t.Errorf("%d %s", w.Code, w.Body)
	}
	m.shows(filmID, "picked")
}

// regression: only the first address was checked against the allowed hosts, not where it led.
func TestRegressionAPictureIsNotFetchedFromWhereARedirectLeads(t *testing.T) {
	inside := tmdbPictures + "/w780/film.jpg"
	web := standInForTheWeb(t, map[string]string{inside: aJPEG("the film"), "router.home/admin": aJPEG("not a poster")})
	if _, err := fetchPicture(context.Background(), "https://"+inside); err != nil {
		t.Fatal(err)
	}
	for _, elsewhere := range []string{"https://router.home/admin", "http://" + tmdbPictures + "/w780/film.jpg"} {
		at := tmdbPictures + "/w780/moved.jpg"
		web.moved[at], web.asked = elsewhere, nil
		if _, err := fetchPicture(context.Background(), "https://"+at); err == nil {
			t.Errorf("followed to %s", elsewhere)
		}
		if len(web.asked) != 1 {
			t.Errorf("asked %v", web.asked)
		}
	}
	web.pages[inside] = "<html>Sign in to the network</html>"
	if _, err := fetchPicture(context.Background(), "https://"+inside); err == nil {
		t.Error("a page was taken for a picture")
	}
}
