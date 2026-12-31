package api

import (
	"net/http/httptest"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func (x shelf) trashAll(names ...string) *httptest.ResponseRecorder {
	ids := make([]string, len(names))
	for i, name := range names {
		ids[i] = `"` + rowID(name) + `"`
	}
	w := httptest.NewRecorder()
	x.h.Trash(w, httptest.NewRequest("POST", "/Items/Trash", strings.NewReader(`{"Ids":[`+strings.Join(ids, ",")+`]}`)))
	return w
}

// Clearing a season's second copies is one press, and has to be one Undo: asked for one at a
// time, only the last came back.
func TestSeveralGoToTheTrashTogetherAndComeBackTogether(t *testing.T) {
	x := aKnownShow(t)
	before := x.held()
	// The show holds both episodes, and one is named again.
	if w := x.trashAll("ep1", "ep2", "ep1"); w.Code != 200 || !strings.Contains(w.Body.String(), `"Trashed":2`) {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if got := contents(x.root); len(got) != 0 {
		t.Errorf("still on the disk: %v", got)
	}
	if w := x.undo(); w.Code != 200 {
		t.Fatalf("undo: %d %s", w.Code, w.Body)
	}
	if got := contents(x.root); len(got) != 2 || x.held() != before {
		t.Errorf("not all of it is back: %v", got)
	}
}

func TestSeveralGoToTheTrashOrNoneDoes(t *testing.T) {
	x := aKnownShow(t)
	before := x.held()
	if w := x.trashAll("ep1", "nobody"); w.Code != 404 {
		t.Errorf("one that is not there answered %d", w.Code)
	}
	// The second file cannot be moved, so the first goes back.
	os.MkdirAll(filepath.Join(x.root, "Locked"), 0o755)
	x.file("ep3", "show", "Locked/03.mkv")
	os.Chmod(filepath.Join(x.root, "Locked"), 0o555)
	defer os.Chmod(filepath.Join(x.root, "Locked"), 0o755)
	held := x.held()
	if w := x.trashAll("ep1", "ep3"); w.Code == 200 {
		t.Errorf("answered %d with a file that could not be moved", w.Code)
	}
	if got := contents(x.root); len(got) != 3 || x.held() != held || before == held {
		t.Errorf("something is gone: %v", got)
	}
	for _, body := range []string{``, `{}`, `{"Ids":[]}`, `{"Ids":["../x"]}`} {
		w := httptest.NewRecorder()
		if x.h.Trash(w, httptest.NewRequest("POST", "/Items/Trash", strings.NewReader(body))); w.Code != 400 {
			t.Errorf("%q answered %d", body, w.Code)
		}
	}
}
