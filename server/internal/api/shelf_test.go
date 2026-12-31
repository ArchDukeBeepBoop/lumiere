package api

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"testing"

	"lumiere-server/internal/jellyfin"
	"lumiere-server/internal/store"
)

func TestALibrarysTitlesComeByFilterOrderAndPage(t *testing.T) {
	db, err := store.Open(filepath.Join(t.TempDir(), "library.db"))
	if err != nil {
		t.Fatal(err)
	}
	defer db.Close()
	const view, folder = "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa", "bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb"
	if _, err := db.DB.Exec(`INSERT INTO library_folder (view_id, folder_id) VALUES (?, ?)`, view, folder); err != nil {
		t.Fatal(err)
	}
	for i, name := range []string{"Ash", "Birch", "Cedar", "Elm"} {
		if _, err := db.DB.Exec(`INSERT INTO item (id, library_id, type, name, sort_name, community_rating) VALUES (?, ?, 'Movie', ?, ?, ?)`,
			name, folder, name, name, 5+i); err != nil {
			t.Fatal(err)
		}
	}
	h := &StandingsHandler{Store: db, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /Lumiere/Libraries/{id}/Titles", h.Titles)
	mux.HandleFunc("GET /Lumiere/Libraries/{id}/Choices", h.Choices)
	ask := func(path string, into any) {
		t.Helper()
		w := httptest.NewRecorder()
		mux.ServeHTTP(w, httptest.NewRequest("GET", "/Lumiere/Libraries/"+view+path, nil))
		if w.Code != http.StatusOK || json.Unmarshal(w.Body.Bytes(), into) != nil {
			t.Fatalf("%s answered %d: %s", path, w.Code, w.Body)
		}
	}
	var page jellyfin.ItemsResponse
	ask("/Titles?SortBy=Rated&MinRating=6&StartIndex=1&Limit=1", &page)
	if page.TotalRecordCount != 3 || len(page.Items) != 1 || page.Items[0].Name != "Cedar" {
		t.Errorf("the second best of three: %d titles, %+v", page.TotalRecordCount, page.Items)
	}
	page = jellyfin.ItemsResponse{}
	ask("/Titles?SortBy=Name", &page)
	if len(page.Items) != 4 || page.Items[0].Name != "Ash" || page.Items[3].Name != "Elm" {
		t.Errorf("all by name: %+v", page.Items)
	}
	page = jellyfin.ItemsResponse{}
	ask("/Titles?SortBy=Name&Named=ED%20c", &page)
	if len(page.Items) != 1 || page.Items[0].Name != "Cedar" {
		t.Errorf("every word typed is in the name, in any order: %+v", page.Items)
	}
	ask("/Titles?StartIndex=90", &page)
	if page.TotalRecordCount != 4 {
		t.Errorf("past the end it still says how many there are: %d", page.TotalRecordCount)
	}
	var choices map[string][]store.Choice
	ask("/Choices", &choices)
	if choices["Genres"] == nil && len(choices) == 0 {
		t.Error("nothing to choose from")
	}
	db.Close()
	w := httptest.NewRecorder()
	mux.ServeHTTP(w, httptest.NewRequest("GET", "/Lumiere/Libraries/"+view+"/Titles", nil))
	if w.Code == http.StatusOK {
		t.Error("a library that can't be read is not an empty one")
	}
}
