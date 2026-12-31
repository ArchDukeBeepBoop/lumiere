package api

import (
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// long is a short name for an id, as long as a real one: the route takes no other.
func long(id string) string { return id + strings.Repeat("0", 32-len(id)) }

// packLibrary is a show two episodes in, a starred show, films old and new, and a room of its own.
func packLibrary(t *testing.T) (*store.Store, func(query, body string) []string) {
	s, _ := twoRoomStore(t)
	t.Cleanup(func() { s.Close() })
	run := func(sql string, args ...any) {
		t.Helper()
		if _, err := s.DB.Exec(sql, args...); err != nil {
			t.Fatal(err)
		}
	}
	add := func(id, kind, library, series string, number, minutes int, size int64) {
		id = long(id)
		if series != "" {
			series = long(series)
		}
		run(`INSERT INTO item (id, type, name, is_folder, library_id, series_id, parent_index_number, index_number, runtime_ticks, size, date_created)
			VALUES (?, ?, ?, 0, ?, NULLIF(?, ''), 1, ?, ?, ?, '2026-01-01')`, id, kind, id, library, series, number, int64(minutes)*600_000_000, size)
		run(`INSERT INTO stream (item_id, idx, type, codec) VALUES (?, 0, 'Video', 'hevc')`, id)
	}
	for _, show := range [][2]string{{"aa", "fMain"}, {"bb", "fMain"}, {"cc", "fPriv"}} {
		run(`INSERT INTO item (id, type, name, is_folder, library_id) VALUES (?, 'Series', ?, 1, ?)`, long(show[0]), show[0], show[1])
		for n := 1; n <= 6; n++ {
			add(fmt.Sprintf("%s%d", show[0], n), "Episode", show[1], show[0], n, 25, 300)
		}
	}
	for id, library := range map[string]string{"f1": "fMain", "f2": "fMain", "d1": "fPriv"} {
		add(id, "Movie", library, "", 1, 100, 2_000)
	}
	watched := func(id string) {
		run(`INSERT INTO user_data (item_id, played, play_count, last_played, updated_at) VALUES (?, 1, 1, '2026-01-02', '2026-01-02')`, long(id))
	}
	watched("aa1")
	watched("aa2")
	watched("cc1")
	run(`INSERT INTO user_data (item_id, is_favorite, updated_at) VALUES (?, 1, '2026-01-02')`, long("bb"))
	h := PackHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	return s, func(query, body string) []string {
		t.Helper()
		w := to(h.Pack, "POST", query, body)
		var got struct {
			Items []struct {
				ID          string `json:"Id"`
				LumiereSize int64
			}
		}
		if err := json.Unmarshal(w.Body.Bytes(), &got); err != nil || w.Code != 200 {
			t.Fatalf("%d %s", w.Code, w.Body)
		}
		var ids []string
		for _, it := range got.Items {
			if it.LumiereSize == 0 {
				t.Errorf("%s came without its size", it.ID)
			}
			ids = append(ids, strings.TrimRight(it.ID, "0"))
		}
		return ids
	}
}

func same(t *testing.T, what string, got []string, want string) {
	t.Helper()
	if strings.Join(got, " ") != want {
		t.Errorf("%s: %v, not %s", what, got, want)
	}
}

func TestATripGoesOnWithWhatIsBeingWatched(t *testing.T) {
	_, pack := packLibrary(t)
	same(t, "two hours", pack("", `{"Minutes":100,"From":["watching"]}`), "aa3 aa4 aa5 aa6")
	same(t, "with the next one here already", pack("", `{"Minutes":50,"From":["watching"],"Have":["`+long("aa3")+`"]}`), "aa4 aa5")
	same(t, "a show that isn't wanted", pack("", `{"Minutes":100,"From":["watching"],"Except":["`+long("aa")+`"]}`), "")
	same(t, "a starred show from its start", pack("", `{"Minutes":50,"From":["starred"]}`), "bb1 bb2")
	same(t, "no more than there is room for", pack("", `{"Minutes":600,"Bytes":700,"From":["watching"]}`), "aa3 aa4")
	same(t, "what the device can't play", pack("", `{"Minutes":600,"Skip":["HEVC"]}`), "")
}

func TestATripIsPackedFromOneRoom(t *testing.T) {
	_, pack := packLibrary(t)
	for _, id := range pack("", `{"Minutes":6000}`) {
		if strings.HasPrefix(id, "c") || strings.HasPrefix(id, "d") {
			t.Errorf("%s is the private room's", id)
		}
	}
	same(t, "in the room", pack("Room=private", `{"Minutes":6000}`), "cc2 cc3 cc4 cc5 cc6 d1")
}

func TestABrokenFileIsNotPacked(t *testing.T) {
	s, pack := packLibrary(t)
	s.DB.Exec(`UPDATE item SET missing = 'cut' WHERE id = ?`, long("aa3"))
	same(t, "nor what follows it", pack("", `{"Minutes":600,"From":["watching"]}`), "")
	s.DB.Exec(`UPDATE item SET missing = NULL WHERE id = ?`, long("aa3"))
	s.DB.Exec(`UPDATE item SET size = 0 WHERE id = ?`, long("aa5"))
	same(t, "up to one of no size", pack("", `{"Minutes":600,"From":["watching"]}`), "aa3 aa4")
}

func TestNoTripIsAskedForBadly(t *testing.T) {
	h := PackHandler{Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	for _, body := range []string{`{"Minutes":-1}`, `{"Minutes":`, `[]`} {
		if w := to(h.Pack, "POST", "", body); w.Code != 400 {
			t.Errorf("%s answered %d", body, w.Code)
		}
	}
}
