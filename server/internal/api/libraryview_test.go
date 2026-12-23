package api

import (
	"encoding/json"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// librariesServer is a server with no libraries, and a way to ask it for things.
func librariesServer(t *testing.T) (*store.Store, func(method, path, body string) *httptest.ResponseRecorder) {
	t.Helper()
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	mux := http.NewServeMux()
	LibrariesHandler{Store: s, Log: slog.New(slog.DiscardHandler)}.Register(mux)
	if err := LoadLibraryViews(s); err != nil {
		t.Fatal(err)
	}
	return s, func(method, path, body string) *httptest.ResponseRecorder {
		w := httptest.NewRecorder()
		mux.ServeHTTP(w, httptest.NewRequest(method, path, strings.NewReader(body)))
		if w.Code >= 300 {
			t.Fatalf("%s %s: %d %s", method, path, w.Code, w.Body)
		}
		return w
	}
}

// folderOf is the id titles found under path are filed by.
func folderOf(t *testing.T, s *store.Store, path string) string {
	t.Helper()
	var id string
	if err := s.DB.QueryRow(`SELECT id FROM item WHERE type = 'Folder' AND path = ?`, path).Scan(&id); err != nil {
		t.Fatal(err)
	}
	return id
}

// The folder-to-library map was read once, as the server started. Titles in a
// library made after that named their folder instead of their library, so no app
// knew them for private and they showed outside the Private Room.
func TestRegressionALibraryMadeWhileRunningIsKnownByItsTitles(t *testing.T) {
	s, ask := librariesServer(t)
	first, second := t.TempDir(), t.TempDir()

	var made struct{ Id string }
	body, _ := json.Marshal(map[string]any{"Name": "Films", "CollectionType": "movies", "Paths": []string{first}})
	if err := json.Unmarshal(ask("POST", "/Lumiere/Libraries", string(body)).Body.Bytes(), &made); err != nil || made.Id == "" {
		t.Fatalf("no id for the new library: %v", err)
	}
	if got := LibraryView(folderOf(t, s, first)); got != made.Id {
		t.Errorf("a title in a library just made says it is in %q, want %q", got, made.Id)
	}

	body, _ = json.Marshal(map[string]any{"Path": second})
	ask("POST", "/Lumiere/Libraries/"+made.Id+"/Folders", string(body))
	folder := folderOf(t, s, second)
	if got := LibraryView(folder); got != made.Id {
		t.Errorf("a title in a folder just added says it is in %q, want %q", got, made.Id)
	}

	ask("DELETE", "/Lumiere/Libraries/"+made.Id+"/Folders/"+folder, "")
	if got := LibraryView(folder); got != folder {
		t.Errorf("a folder taken out of its library is still said to be in %q", got)
	}
	kept := folderOf(t, s, first)
	ask("DELETE", "/Lumiere/Libraries/"+made.Id, "")
	if got := LibraryView(kept); got != kept {
		t.Errorf("a library taken away is still named by its folder: %q", got)
	}
}

// A read that fails is no answer, not an empty map: with one, every private
// title would come out of its room until the next read.
func TestRegressionAFailedReadKeepsTheLibraryMap(t *testing.T) {
	s, ask := librariesServer(t)
	path := t.TempDir()
	body, _ := json.Marshal(map[string]any{"Name": "Films", "CollectionType": "movies", "Paths": []string{path}})
	ask("POST", "/Lumiere/Libraries", string(body))
	folder := folderOf(t, s, path)
	before := LibraryView(folder)
	if before == folder {
		t.Fatal("the library isn't known to begin with")
	}
	s.Close()
	if err := LoadLibraryViews(s); err == nil {
		t.Error("a read of a closed database gave no error")
	}
	if got := LibraryView(folder); got != before {
		t.Errorf("after a failed read the title says %q, want %q", got, before)
	}
}
