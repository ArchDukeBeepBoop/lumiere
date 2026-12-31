package api

import (
	"bytes"
	"encoding/json"
	"image"
	"image/jpeg"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/media"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// emptiedFolder is a library whose picture folder was emptied, and the web its pictures
// came from.
type emptiedFolder struct {
	*testing.T
	*PictureKeeper
	store  *store.Store
	images string
	pages  map[string]string
	down   bool
	asked  int
	web    string
}

func newEmptiedFolder(t *testing.T) *emptiedFolder {
	dir := t.TempDir()
	s, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	e := &emptiedFolder{T: t, store: s, images: filepath.Join(dir, "images"), pages: map[string]string{}}
	site := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		e.asked++
		if e.down {
			w.WriteHeader(http.StatusBadGateway)
		} else if body := e.pages[r.URL.Path]; body != "" {
			w.Write([]byte(body))
		} else {
			http.NotFound(w, r)
		}
	}))
	e.web = site.URL
	host, root := aniListHost, CacheRoot
	aniListHost, CacheRoot = site.URL+"/", dir
	t.Cleanup(func() { site.Close(); s.Close(); aniListHost, CacheRoot = host, root })
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	e.PictureKeeper = &PictureKeeper{
		Meta:       &MetadataHandler{Store: s, DataDir: dir, ImageDir: e.images, Log: log},
		Containers: ContainerHandler{Store: s, Log: log, ImageDir: e.images},
		Suggest:    CollectionSuggestHandler{Store: s, DataDir: dir, Log: log},
		Artists:    &ArtistPhotos{Store: s, Log: log, Pictures: site.URL, ImageDir: func() string { return e.images }},
		Copies:     []string{"", filepath.Join(dir, "backups")},
	}
	e.prepare()
	return e
}

func (e *emptiedFolder) exec(query string, args ...any) {
	e.Helper()
	if _, err := e.store.DB.Exec(query, args...); err != nil {
		e.Fatal(err)
	}
}

func (e *emptiedFolder) had(item, kind, file, tag string) string {
	e.Helper()
	at := filepath.Join(e.images, file)
	if err := e.store.SetImage(item, kind, at, tag, 0); err != nil {
		e.Fatal(err)
	}
	return at
}

func (e *emptiedFolder) records(item string) (n int) {
	e.store.DB.QueryRow(`SELECT count(*) FROM image WHERE item_id = ?`, item).Scan(&n)
	return n
}

func aJPEG(of string) string { return "\xff\xd8\xff\xe0 " + of }

func drawPoster(t *testing.T, at string) {
	t.Helper()
	var b bytes.Buffer
	jpeg.Encode(&b, image.NewGray(image.Rect(0, 0, 20, 30)), nil)
	if err := os.WriteFile(at, b.Bytes(), 0o600); err != nil {
		t.Fatal(err)
	}
}

func TestAniListsPicturesComeBackByTheirAddress(t *testing.T) {
	e := newEmptiedFolder(t)
	e.exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('show', 'Series', 'Show', 1), ('s1', 'Season', 'Season 1', 1), ('s2', 'Season', 'Season 2', 1), ('s3', 'Season', 'Season 3', 1)`)
	e.store.SaveAniListNode(anilist.Node{ID: 1, Romaji: "Show", Cover: e.web + "/cover.jpg", Banner: e.web + "/banner.jpg"})
	e.store.SaveAniListNode(anilist.Node{ID: 2, Romaji: "Show 2", Cover: e.web + "/withdrawn.jpg"})
	e.pages["/cover.jpg"], e.pages["/banner.jpg"] = aJPEG("cover"), aJPEG("banner")
	season := e.had("s1", "Primary", "seasons/s1.jpg", artTag(e.web+"/cover.jpg"))
	banner := e.had("show", "Backdrop", "anilist/show-backdrop.jpg", artTag(e.web+"/banner.jpg"))
	e.had("s2", "Primary", "seasons/s2.jpg", artTag(e.web+"/withdrawn.jpg"))
	e.had("s3", "Primary", "seasons/s3.jpg", artTag("an address no entry has now"))
	e.store.SetItemValue("s3", "season:anilist", "9")
	before, _ := e.store.LatestChange()

	e.once(&e.PictureKeeper.web)
	for at, want := range map[string]string{season: aJPEG("cover"), banner: aJPEG("banner")} {
		if got, _ := os.ReadFile(at); string(got) != want {
			t.Errorf("%s holds %q", filepath.Base(at), got)
		}
	}
	if e.records("s1") != 1 || e.records("show") != 1 {
		t.Error("the same picture back leaves its record as it was")
	}
	if e.records("s2") != 0 || e.records("s3") != 0 || valueOf(t, e.store, "s3", "season:anilist") != "" {
		t.Error("a season whose cover is gone for good can be looked up again")
	}
	if changes, _ := e.store.ChangesSince(before, 100); len(changes.Changed) != 2 {
		t.Errorf("clients are told of the two that changed, not of %v", changes.Changed)
	}
	if left, of := e.Left(); left != 0 || of != 0 {
		t.Errorf("%d of %d left after the round", left, of)
	}
}

func TestASiteThatIsAwayLosesNothing(t *testing.T) {
	e := newEmptiedFolder(t)
	e.store.SaveAniListNode(anilist.Node{ID: 1, Romaji: "Show", Cover: e.web + "/cover.jpg"})
	ids := strings.Split("abcdefghijkl", "")
	for _, id := range ids {
		e.exec(`INSERT INTO item (id, type, name, is_folder) VALUES (?, 'Season', 'Season', 1)`, id)
		e.had(id, "Primary", "seasons/"+id+".jpg", artTag(e.web+"/cover.jpg"))
	}
	e.down = true
	if e.once(&e.PictureKeeper.web) {
		t.Error("nothing came: it waits to be asked, rather than coming back by itself")
	}
	for _, id := range ids {
		if e.records(id) != 1 {
			t.Fatalf("%s lost its record to a site that was away", id)
		}
	}
	if e.asked != siteFailures {
		t.Errorf("asked %d times of a site that was away", e.asked)
	}
}

func TestArtistsPhotosComeBack(t *testing.T) {
	e := newEmptiedFolder(t)
	e.exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('a', 'MusicArtist', 'A', 1), ('b', 'MusicArtist', 'B', 1)`)
	e.exec(`INSERT INTO artist_photo (item_id, file, asked_at) VALUES ('a', 'A.jpg', ''), ('b', 'B.jpg', '')`)
	e.pages[commonsPaths("A.jpg")[1]], e.pages[commonsPaths("B.jpg")[1]] = aJPEG("a"), aJPEG("b, retouched")
	was := func(body string) string { p, _ := metadata.PictureOf([]byte(aJPEG(body))); return p.Tag }
	a := e.had("a", "Primary", "artists/a.jpg", was("a"))
	e.had("b", "Primary", "artists/b.jpg", was("b"))
	e.once(&e.PictureKeeper.web)
	if got, _ := os.ReadFile(a); string(got) != aJPEG("a") {
		t.Errorf("a has %q", got)
	}
	var tag string
	e.store.DB.QueryRow(`SELECT tag FROM image WHERE item_id = 'b'`).Scan(&tag)
	if tag != was("b, retouched") {
		t.Error("a photo that has changed goes by its new name, or clients keep the old one")
	}
}

func TestAHandPickedPictureComesBackFromItsCopy(t *testing.T) {
	e := newEmptiedFolder(t)
	e.exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('film', 'Movie', 'Film', 0), ('other', 'Movie', 'Other', 0)`)
	p, _ := metadata.PictureOf([]byte(aJPEG("mine")))
	at := e.had("film", "Primary", "chosen/film-primary.jpg", p.Tag)
	e.had("other", "Primary", "chosen/other-primary.jpg", p.Tag)
	copies := filepath.Join(e.Copies[1], "chosen")
	os.MkdirAll(copies, 0o700)
	os.WriteFile(filepath.Join(copies, "film-primary.jpg"), p.Body, 0o600)
	os.WriteFile(filepath.Join(copies, "other-primary.jpg"), []byte(aJPEG("an earlier choice")), 0o600)
	e.once(&e.PictureKeeper.web)
	if got, _ := os.ReadFile(at); string(got) != aJPEG("mine") {
		t.Errorf("came back as %q", got)
	}
	if e.records("other") != 1 {
		t.Error("with no key to look it up with, the record is all there is")
	}
}

// regression: a collection's poster was remade from the one member whose picture was there.
func TestRegressionAComposedPosterWaitsForItsParts(t *testing.T) {
	e := newEmptiedFolder(t)
	e.exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('set', 'BoxSet', 'Set', 1), ('a', 'Movie', 'A', 0), ('b', 'Movie', 'B', 0)`)
	e.exec(`INSERT INTO link (parent_id, child_id, position) VALUES ('set', 'a', 0), ('set', 'b', 1)`)
	parts := []string{e.had("a", "Primary", "frames/a.jpg", "ta"), e.had("b", "Primary", "frames/b.jpg", "tb")}
	os.MkdirAll(filepath.Dir(parts[0]), 0o755)
	drawPoster(t, parts[0])
	poster := e.had("set", "Primary", "set-mosaic.jpg", "mosaic-as-it-was")
	e.store.SetItemValue("set", "art:mosaic", "1")

	e.once(&e.PictureKeeper.web)
	if _, err := os.Stat(poster); err == nil {
		t.Fatal("made from one of two")
	}
	drawPoster(t, parts[1])
	e.once(&e.PictureKeeper.web)
	if _, err := os.Stat(poster); err != nil {
		t.Errorf("not made: %v", err)
	}
}

func TestWhatIsOnAScreenIsTakenFirst(t *testing.T) {
	e := newEmptiedFolder(t)
	order := []store.LostPicture{{Path: "a"}, {Path: "b"}, {Path: "c"}, {Path: "d"}}
	todo := map[string]store.LostPicture{}
	for _, l := range order {
		todo[l.Path] = l
	}
	var got string
	for {
		if len(got) == 1 {
			e.Lost("c")
			e.Lost("d")
			e.Lost("not one of these")
		}
		l, ok := e.next(todo, &order)
		if !ok {
			break
		}
		got += l.Path
	}
	if got != "adcb" {
		t.Errorf("taken in the order %s", got)
	}
}

// regression: "no such picture" was answered with "keep this for a year", so a poster that
// came back stayed blank on every device that had asked in the meantime.
func TestRegressionAMissingPictureIsNotRememberedAsMissing(t *testing.T) {
	e := newEmptiedFolder(t)
	e.exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('f1f1f1f1f1f1f1f1f1f1f1f1f1f1f1f1', 'Movie', 'Film', 0)`)
	at := e.had("f1f1f1f1f1f1f1f1f1f1f1f1f1f1f1f1", "Primary", "metadata/f1-primary.jpg", "tag1")
	var lost []string
	h := ImagesHandler{Store: e.store, Cache: &media.ImageCache{Dir: e.images}, Log: e.log(), Lost: func(path string) { lost = append(lost, path) }}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /Items/{id}/Images/{kind}", h.Image)
	ask := func() *httptest.ResponseRecorder {
		w := httptest.NewRecorder()
		mux.ServeHTTP(w, httptest.NewRequest("GET", "/Items/f1f1f1f1f1f1f1f1f1f1f1f1f1f1f1f1/Images/Primary", nil))
		return w
	}
	w := ask()
	if w.Code != 404 || w.Header().Get("Cache-Control") != "no-store" || w.Header().Get("ETag") != "" {
		t.Errorf("a missing file is answered %d, %v", w.Code, w.Header())
	}
	if len(lost) != 1 || lost[0] != at {
		t.Errorf("the keeper heard of %v", lost)
	}
	os.MkdirAll(filepath.Dir(at), 0o755)
	os.WriteFile(at, []byte(aJPEG("back")), 0o600)
	if w := ask(); w.Code != 200 || !strings.Contains(w.Header().Get("Cache-Control"), "immutable") {
		t.Errorf("there again, it is answered %d, %v", w.Code, w.Header())
	}
}

func TestSettingsCanSayHowManyAreLeft(t *testing.T) {
	e := newEmptiedFolder(t)
	e.Meta.Pictures = func() (int, int) { return 12, 40 }
	w := httptest.NewRecorder()
	e.Meta.Status(w, httptest.NewRequest("GET", "/Metadata/Status", nil))
	var got MetadataProgress
	json.Unmarshal(w.Body.Bytes(), &got)
	if got.PicturesLeft != 12 || got.PicturesOf != 40 || got.Running {
		t.Errorf("%+v", got)
	}
}
