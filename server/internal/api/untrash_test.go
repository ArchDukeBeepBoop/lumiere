package api

import (
	"fmt"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"sort"
	"strings"
	"testing"
	"time"
)

func (x shelf) undo() *httptest.ResponseRecorder {
	w := httptest.NewRecorder()
	x.h.Untrash(w, httptest.NewRequest("POST", "/Items/Untrash", nil))
	return w
}

// held is every row about the titles on the shelf, but for the change feed.
func (x shelf) held() string {
	x.t.Helper()
	var out []string
	for _, table := range []string{"item", "image", "item_value", "person", "user_data", "link", "removed_item"} {
		rows, err := x.s.DB.Query(`SELECT * FROM ` + table)
		if err != nil {
			x.t.Fatal(err)
		}
		columns, _ := rows.Columns()
		for rows.Next() {
			values := make([]any, len(columns))
			at := make([]any, len(columns))
			for i := range values {
				at[i] = &values[i]
			}
			rows.Scan(at...)
			out = append(out, fmt.Sprint(table, values))
		}
		rows.Close()
	}
	sort.Strings(out)
	return strings.Join(out, "\n")
}

// aKnownShow is a show whose rows no scan could make again: matched, with a picture, in a
// collection and half watched, under ids of its own.
func aKnownShow(t *testing.T) shelf {
	x := newShelf(t)
	x.row("show", "Series", "lib", "", filepath.Join(x.root, "Show"))
	x.row("season", "Season", "show", "show", "")
	x.file("ep1", "show", "Show/01.mkv")
	x.file("ep2", "show", "Show/02.mkv")
	x.row("mine", "BoxSet", "", "", "")
	x.s.AddLinks(rowID("mine"), []string{rowID("show")})
	x.s.SetItemValue(rowID("show"), "provider:Tmdb", "42")
	x.s.SetImage(rowID("show"), "Primary", "/pictures/show.jpg", "tag", 0)
	x.s.DB.Exec(`INSERT INTO person (item_id, person_id, name, role, type, sort_order) VALUES (?, 'p', 'Someone', 'Lead', 'Actor', 0)`, rowID("show"))
	x.s.DB.Exec(`INSERT INTO user_data (item_id, played, play_count, position_ticks, updated_at) VALUES (?, 0, 3, 90071992547409931, 'then')`, rowID("ep1"))
	x.s.DB.Exec(`UPDATE item SET community_rating = 7.25 WHERE id = ?`, rowID("show"))
	return x
}

// regression: Undo of Move to Trash put the files back and nothing else, so the next scan
// filed them as new: no match, no pictures, in no collection, and unwatched.
func TestRegressionUndoPutsTheTitlesBackAndNotOnlyTheirFiles(t *testing.T) {
	x := aKnownShow(t)
	before := x.held()
	if w := x.delete("show"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if strings.Contains(x.held(), "Someone") || len(contents(x.root)) != 0 {
		t.Fatal("not deleted")
	}
	if w := x.undo(); w.Code != 200 || !strings.Contains(w.Body.String(), `"Restored":1`) {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	if got := contents(x.root); len(got) != 2 {
		t.Errorf("on the disk: %v", got)
	}
	if after := x.held(); after != before {
		t.Errorf("before:\n%s\nafter:\n%s", before, after)
	}
	// Once only: a second Undo has nothing to do.
	if w := x.undo(); w.Code != http.StatusGone {
		t.Errorf("a second undo answered %d, want 410", w.Code)
	}
}

// regression: an Undo that failed, its drive unplugged perhaps, forgot what it was for.
func TestRegressionAnUndoThatCouldNotBeDoneCanBeTriedAgain(t *testing.T) {
	x := aKnownShow(t)
	before := x.held()
	if w := x.delete("show"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	os.Chmod(x.root, 0o555) // nothing can be put there for now
	defer os.Chmod(x.root, 0o755)
	if w := x.undo(); w.Code != http.StatusConflict {
		t.Errorf("answered %d with nothing put back, want 409", w.Code)
	}
	if strings.Contains(x.held(), "Someone") {
		t.Error("the show is back without its files")
	}
	os.Chmod(x.root, 0o755)
	if w := x.undo(); w.Code != 200 {
		t.Fatalf("the second time: %d %s", w.Code, w.Body)
	}
	if after := x.held(); after != before {
		t.Errorf("before:\n%s\nafter:\n%s", before, after)
	}
}

// What cannot come back is left out, and what was filed there meanwhile stays.
func TestUndoNeverBringsBackATitleWithoutItsFile(t *testing.T) {
	x := aKnownShow(t)
	x.s.SetImage(rowID("ep1"), "Primary", "/pictures/one.jpg", "tag", 0)
	if w := x.delete("show"); w.Code != 200 {
		t.Fatalf("%d %s", w.Code, w.Body)
	}
	// Taken out of the Trash by hand, and something else is where the other was.
	os.RemoveAll(filepath.Join(x.trash, "Show"))
	os.MkdirAll(filepath.Join(x.root, "Show"), 0o755)
	os.WriteFile(filepath.Join(x.root, "Show", "01.mkv"), []byte("another"), 0o644)
	x.row("new", "Episode", "", "", filepath.Join(x.root, "Show", "01.mkv"))
	x.undo()
	var back int
	x.s.DB.QueryRow(`SELECT count(*) FROM item WHERE id IN (?, ?)`, rowID("ep1"), rowID("ep2")).Scan(&back)
	if back != 0 {
		t.Errorf("%d episodes came back without a file of their own", back)
	}
	x.s.DB.QueryRow(`SELECT count(*) FROM image WHERE item_id = ?`, rowID("ep1")).Scan(&back)
	if back != 0 {
		t.Error("and one's picture did, with no title to belong to")
	}
	if got := contents(x.root); len(got) != 1 || got[0] != "another" {
		t.Errorf("on the disk: %v", got)
	}
}

func TestUndoIsForTenMinutes(t *testing.T) {
	x := aKnownShow(t)
	x.delete("show")
	lastTrashMu.Lock()
	lastTrash.At = time.Now().Add(-untrashWindow - time.Minute)
	lastTrashMu.Unlock()
	if w := x.undo(); w.Code != http.StatusGone {
		t.Errorf("answered %d, want 410", w.Code)
	}
	if got := contents(x.trash); len(got) != 2 {
		t.Errorf("in the Trash: %v", got)
	}
}
