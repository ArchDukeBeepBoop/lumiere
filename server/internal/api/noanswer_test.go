package api

import (
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"reflect"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// answersWithout are the handlers that need no library for their answer, and what they go by.
var answersWithout = map[string]string{
	"ItemsHandler.ScheduledTasks":                  "a list this server never has anything in",
	"AuthHandler.QuickConnectEnabled":              "never offered here",
	"AuthHandler.PublicUsers":                      "never says who has an account",
	"AuthHandler.CreateAccount":                    "refused from anywhere but this Mac",
	"AuthHandler.ChangePassword":                   "nobody is signed in",
	"AuthHandler.CurrentUser":                      "nobody is signed in",
	"AuthHandler.Devices":                          "nobody is signed in",
	"AuthHandler.RenewSignIn":                      "nobody is signed in",
	"AuthHandler.SignOutDevice":                    "nobody is signed in",
	"HealthHandler.UndoMove":                       "kept in memory",
	"RemovalHandler.Untrash":                       "kept in memory",
	"LibrariesHandler.Browse":                      "folders on the disk",
	"MetadataHandler.SetKey":                       "a file",
	"SubtitleHandler.SetKey":                       "a file",
	"SubtitleHandler.Status":                       "files",
	"ArtworkHandler.Remote":                        "without a key there is nowhere to look",
	"MetadataHandler.Frames":                       "goes on in the background",
	"CollectionSuggestHandler.RunAniList":          "goes on in the background",
	"CollectionSuggestHandler.SetAniListLibraries": "goes on in the background",
	"CollectionSuggestHandler.SetFranchiseNames":   "goes on in the background",
}

func TestRegressionAnUnreadableLibraryIsNeitherGoneNorEmpty(t *testing.T) {
	dir := t.TempDir()
	db, err := store.Open(filepath.Join(dir, "data"))
	if err != nil {
		t.Fatal(err)
	}
	db.Close()
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	images := filepath.Join(dir, "images")
	items := ItemsHandler{Store: db, Log: log}
	watch := WatchHandler{Store: db, Log: log}
	handlers := []any{items, HealthHandler{Store: db, Log: log}, &MetadataHandler{Store: db, DataDir: dir, ImageDir: images, Log: log},
		SubtitleHandler{Store: db, DataDir: dir, Log: log}, LibrariesHandler{Store: db, Log: log},
		AuthHandler{Store: db, Log: log, Throttle: NewThrottle()}, PlaybackHandler{Store: db, Log: log},
		ImagesHandler{Store: db, Log: log}, IdentifyHandler{Store: db, DataDir: dir, ImageDir: images, Log: log},
		EditHandler{Store: db, Log: log}, RemovalHandler{Store: db, Log: log}, LinkedHandler{Store: db, Log: log},
		ItemRefreshHandler{Store: db, DataDir: dir, ImageDir: images, Log: log},
		ArtworkHandler{Store: db, DataDir: dir, ImageDir: images, Log: log}, EpisodeImagesHandler{Store: db, ImageDir: images, Log: log},
		ContainerHandler{Store: db, Items: items, Log: log, ImageDir: images},
		CollectionSuggestHandler{Store: db, DataDir: dir, Log: log}, &StandingsHandler{Store: db, DataDir: dir, Log: log},
		LyricsHandler{Store: db}, ConvertHandler{Store: db, Log: log}, PrivateHandler{Store: db}}
	const id = "0123456789abcdef0123456789abcdef"
	body := strings.ReplaceAll(`{"Ids":["ID"],"ItemIds":["ID"],"Id":"ID","ItemId":"ID","Folder":"ID","Moves":[{"From":"/x/a","To":"/x/b"}],"Name":"n","Key":"k","Kind":"Primary",
		"Entries":[["/x"]],"Rules":{"Match":"all","Rules":[{"Field":"genre","Op":"is","Value":"Drama"}]},"Order":["ID"],"Libraries":["ID"],"Url":"https://image.tmdb.org/t/p/original/a.jpg"}`, "ID", id)
	call := func(name string, h http.HandlerFunc) {
		if answersWithout[strings.TrimPrefix(strings.TrimPrefix(name, "*"), "api.")] != "" {
			return
		}
		body := body
		if strings.HasSuffix(name, ".Upload") {
			body = aJPEG("a poster")
		}
		for _, method := range []string{"GET", "POST"} {
			r := httptest.NewRequest(method, "/x?Name=n&Room=private&SearchTerm=name&Limit=5&Kind=recent&Ids="+id+"&ParentId="+id+"&SeriesId="+id+"&ArtistIds="+id, strings.NewReader(body))
			for _, part := range []string{"id", "itemId", "seriesId", "userId", "target", "source", "mediaSourceId", "tmdb", "folder", "fileId"} {
				r.SetPathValue(part, id)
			}
			r.SetPathValue("target", "fedcba9876543210fedcba9876543210")
			r.SetPathValue("tmdb", "42")
			r.SetPathValue("kind", "Primary")
			r.SetPathValue("index", "0")
			w := httptest.NewRecorder()
			h(w, r)
			if w.Code < 500 && w.Code != 400 {
				t.Errorf("%s (%s) answered %d %s", name, method, w.Code, strings.TrimSpace(fmt.Sprintf("%.60s", w.Body.String())))
			}
			if method == "GET" && w.Code == 400 {
				t.Logf("%s: 400 %.80s", name, w.Body.String())
			}
		}
	}
	signature := reflect.TypeOf(func(http.ResponseWriter, *http.Request) {})
	for _, h := range handlers {
		v := reflect.ValueOf(h)
		for i := range v.NumMethod() {
			if v.Method(i).Type() == signature {
				call(v.Type().String()+"."+v.Type().Method(i).Name, v.Method(i).Interface().(func(http.ResponseWriter, *http.Request)))
			}
		}
	}
	// These answer 400 to a kind they don't know.
	ask := func(h http.HandlerFunc, query string) {
		w := httptest.NewRecorder()
		h(w, httptest.NewRequest("GET", "/x?ParentId="+id+"&"+query, nil))
		if w.Code != http.StatusInternalServerError {
			t.Errorf("music, %s: %d %.60s", query, w.Code, w.Body)
		}
	}
	for kind := range store.MusicShelves {
		ask(items.MusicShelf, "Kind="+kind)
	}
	for _, seed := range []string{"Seed=" + id, "Genre=Rock", "Decade=1990", "Station=you"} {
		ask(items.MusicRadio, seed)
	}
	call("played", watch.Played(true))
	call("favorite", watch.Favorite(true))
	call("stopped", watch.Playing(true))
}
