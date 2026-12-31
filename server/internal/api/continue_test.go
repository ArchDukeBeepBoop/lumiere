package api

import (
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"lumiere-server/internal/handoff"
	"lumiere-server/internal/store"
)

// What a phone plays goes on on the TV, and only between devices of one account.
func TestATitleGoesOnOnAnotherDevice(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	for _, who := range []string{"me", "guest"} {
		s.DB.Exec(`INSERT INTO account (id, username, updated_at) VALUES (?, ?, '2026-01-01')`, who, who)
	}
	const app = "Lumiere Android"
	for _, d := range [][3]string{{"phone", "me", app}, {"tv", "me", app}, {"mac", "me", "Lumiere"}, {"theirs", "guest", app}, {"lost", "me", app}} {
		if err := s.IssueToken(d[0], d[1], store.SessionInfo{Device: "The " + d[0], DeviceID: "id-" + d[0], Client: d[2]}); err != nil {
			t.Fatal(err)
		}
	}
	// Signed in again: still one device. And one that nobody has used for months.
	s.IssueToken("tv2", "me", store.SessionInfo{Device: "The tv", DeviceID: "id-tv", Client: app})
	s.DB.Exec(`UPDATE token SET last_seen = '2026-01-01T00:00:00Z' WHERE device_id = 'id-lost'`)

	mux := http.NewServeMux()
	ContinueHandler{Store: s, Desk: handoff.New(), Log: slog.New(slog.NewTextHandler(io.Discard, nil))}.Register(mux)
	guarded := Auth{Store: s}.RequireAuth(mux)
	ask := func(from, method, path, body string) (int, map[string]any) {
		req := httptest.NewRequest(method, path, strings.NewReader(body))
		req.Header.Set("Authorization", fmt.Sprintf(`MediaBrowser Client=%q, Device="The %s", DeviceId="id-%s", Token=%q`, app, from, from, from))
		rec := httptest.NewRecorder()
		guarded.ServeHTTP(rec, req)
		var said map[string]any
		json.Unmarshal(rec.Body.Bytes(), &said)
		return rec.Code, said
	}

	_, said := ask("phone", "GET", "/Lumiere/Continue", "")
	list := said["Devices"].([]any)
	if len(list) != 1 || list[0].(map[string]any)["Name"] != "The tv" || list[0].(map[string]any)["Open"] != false {
		t.Fatalf("the phone is offered %v", list)
	}
	tv := list[0].(map[string]any)["Id"].(string)
	const film = "0123456789abcdef0123456789abcdef"
	send := fmt.Sprintf(`{"To":%q,"Item":%q,"Position":61.5}`, tv, film)

	if code, _ := ask("theirs", "POST", "/Lumiere/Continue", send); code != http.StatusNotFound {
		t.Errorf("another account sent to it: %d", code)
	}
	for _, wrong := range []string{`{`, fmt.Sprintf(`{"To":%q}`, tv), fmt.Sprintf(`{"To":%q,"Item":%q,"Position":-1}`, tv, film)} {
		if code, _ := ask("phone", "POST", "/Lumiere/Continue", wrong); code != http.StatusBadRequest {
			t.Errorf("%s: %d", wrong, code)
		}
	}

	// Shut: nobody is kept waiting, and it is there on opening.
	start := time.Now()
	if _, said = ask("phone", "POST", "/Lumiere/Continue", send); said["Open"] != false || said["Taken"] != false || time.Since(start) > 2*time.Second {
		t.Errorf("sent to a TV that is off: %v after %v", said, time.Since(start))
	}
	if code, _ := ask("theirs", "GET", "/Lumiere/Continue/Waiting", ""); code != http.StatusNoContent {
		t.Errorf("another account was given it: %d", code)
	}
	ask("phone", "GET", "/Lumiere/Continue/Waiting?kind=phone", "")
	ask("phone", "POST", "/Lumiere/Continue", send)
	code, offer := ask("tv", "GET", "/Lumiere/Continue/Waiting?kind=tv", "")
	if code != 200 || offer["Item"] != film || offer["Position"] != 61.5 || offer["From"] != "The phone" || offer["Kind"] != "phone" {
		t.Fatalf("on opening: %d %v", code, offer)
	}
	answer := "/Lumiere/Continue/" + offer["Id"].(string) + "?taken=1"
	if code, _ := ask("phone", "DELETE", answer, ""); code != http.StatusNotFound {
		t.Errorf("answered from another device: %d", code)
	}
	if code, _ := ask("tv", "DELETE", answer, ""); code != http.StatusNoContent {
		t.Errorf("answering: %d", code)
	}

	// Open: held until it is taken there.
	go func() {
		_, offer := ask("tv", "GET", "/Lumiere/Continue/Waiting?kind=tv&wait=5", "")
		ask("tv", "DELETE", fmt.Sprintf("/Lumiere/Continue/%v?taken=1", offer["Id"]), "")
	}()
	if _, said = ask("phone", "GET", "/Lumiere/Continue", ""); said["Devices"].([]any)[0].(map[string]any)["Kind"] != "tv" {
		t.Errorf("open: %v", said)
	}
	if _, said = ask("phone", "POST", "/Lumiere/Continue", send); said["Open"] != true || said["Taken"] != true {
		t.Errorf("taken at once: %v", said)
	}
}
