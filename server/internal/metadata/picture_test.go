package metadata

import (
	"context"
	"testing"
)

// regression: a page a hotel's network sent in place of a poster was kept as the poster.
func TestRegressionOnlyAPictureIsKeptAsOne(t *testing.T) {
	e := emptyLibrary(t)
	e.web.pages["/t/p/w780/film.jpg"] = "<html>Sign in to the network</html>"
	e.had("film", "Primary", "metadata", jpeg("the film"))
	e.run()
	if !e.shot("film", "Primary") {
		t.Error("the record is gone")
	}
	if err := e.r.fetchImage("film", "Primary", "w780/film.jpg"); err == nil {
		t.Error("a page was taken for a picture")
	}
}

// regression: a still that did not download was marked as asked for, and never asked for
// again.
func TestRegressionAStillThatDidNotComeIsAskedForAgain(t *testing.T) {
	e := emptyLibrary(t)
	batch := SeasonBatch{TmdbID: "100", Season: 1, Episodes: map[int][]string{1: {"e1"}, 2: {"e2"}}}
	e.web.pages["/3/tv/100/season/1"] = `{"episodes":[{"episode_number":1,"name":"Pilot","still_path":"/away.jpg"},{"episode_number":2,"name":"Second"}]}`
	asked := func(id string) bool {
		v, _ := e.store.ItemValue(id, "episode:enriched")
		return v != ""
	}
	e.web.pages["/t/p/w780/away.jpg"] = "<html>Sign in to the network</html>"
	if _, err := e.r.EnrichEpisodes(context.Background(), batch); err != nil {
		t.Fatal(err)
	}
	if asked("e1") || !asked("e2") {
		t.Errorf("marked as answered: the one whose picture did not come %v, the one with none %v", asked("e1"), asked("e2"))
	}
	e.web.pages["/t/p/w780/away.jpg"] = jpeg("the pilot")
	if n, err := e.r.EnrichEpisodes(context.Background(), batch); n != 1 || err != nil || !asked("e1") {
		t.Errorf("the next time: %d, %v", n, err)
	}
}

func TestAPictureIsNamedByItsBytes(t *testing.T) {
	webp := append([]byte("RIFF\x00\x00\x00\x00WEBPVP8 "), make([]byte, 8)...)
	for want, body := range map[string][]byte{".webp": webp, ".png": []byte("\x89PNG\r\n\x1a\n........"), ".jpg": {0xFF, 0xD8, 0xFF, 0xE0, 0, 0}} {
		if p, err := PictureOf(body); err != nil || p.Ext != want {
			t.Errorf("named %q (%v), want %s", p.Ext, err, want)
		}
	}
}
