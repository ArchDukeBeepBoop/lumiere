package api

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"

	"lumiere-server/internal/store"
)

// A phone that had been updated was still listed with the version it signed in with.
func TestRegressionADevicesVersionIsKeptAsItUpdates(t *testing.T) {
	data := t.TempDir()
	s, err := store.Open(filepath.Join(data, "db"))
	if err != nil {
		t.Fatal(err)
	}
	s.DB.Exec(`INSERT INTO account (id, username, updated_at) VALUES ('me', 'me', '2026-01-01')`)
	for _, token := range []string{"mac", "phone", "tv", "old"} {
		s.IssueToken(token, "me", store.SessionInfo{Client: "Lumiere Android", Device: token, DeviceID: token, Version: "1.356.690"})
	}
	for dir, code := range map[string]string{"": "522457", "phone": "524000"} {
		os.MkdirAll(filepath.Join(data, "android", dir), 0o755)
		os.WriteFile(filepath.Join(data, "android", dir, "version.json"), []byte(`{"VersionCode": `+code+`}`), 0o644)
	}
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	auth, android := AuthHandler{Store: s, Log: log, DataDir: data}, AndroidHandler{Store: s, Log: log, DataDir: data}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /Lumiere/Devices", auth.Devices)
	mux.HandleFunc("GET /Lumiere/Android/Latest", android.Latest)
	mux.HandleFunc("GET /Lumiere/Android/{channel}/Latest", android.Latest)
	guarded := Auth{Store: s}.RequireAuth(mux)
	ask := func(path, header, value string) []byte {
		req := httptest.NewRequest("GET", path, nil)
		req.Header.Set(header, value)
		rec := httptest.NewRecorder()
		guarded.ServeHTTP(rec, req)
		if rec.Code != 200 {
			t.Fatalf("%s: %d", path, rec.Code)
		}
		return rec.Body.Bytes()
	}
	is := func(token, client, version string) string {
		return `MediaBrowser Client="` + client + `", Version=` + version + `, Token="` + token + `"`
	}
	list := func() map[string]store.SignedInDevice {
		var got struct{ Devices []store.SignedInDevice }
		json.Unmarshal(ask("/Lumiere/Devices", "Authorization", is("mac", "Lumiere", `"1.7.0"`)), &got)
		out := map[string]store.SignedInDevice{}
		for _, d := range got.Devices {
			out[d.Device] = d
		}
		return out
	}

	ask("/Lumiere/Android/phone/Latest", "Authorization", is("phone", "Lumiere Android", `"1.7.0", Build="523000"`))
	ask("/Lumiere/Android/Latest", "Authorization", is("tv", "Lumiere Android", `"1.362.1177"`))
	// A film's own requests carry the token alone.
	ask("/Lumiere/Android/phone/Latest", "X-Emby-Token", "phone")
	got := list()
	if d := got["phone"]; d.Version != "1.7.0" || d.Built != "2026-12-30T04:40:00Z" || d.Update != "waiting" {
		t.Errorf("the phone: %+v", d)
	}
	// Named by its build, as they were before: said as a day, and as new as the copy here.
	if d := got["tv"]; d.Version != "" || d.Built != "2026-12-29T19:37:00Z" || d.Update != "none" {
		t.Errorf("the TV: %+v", d)
	}
	// Nothing heard since it signed in: which app it is isn't known, so nothing is said of updates.
	if d := got["old"]; d.Built != "2026-12-23T11:30:00Z" || d.Update != "" {
		t.Errorf("one not heard from: %+v", d)
	}
	if d := got["mac"]; d.Version != "1.7.0" || d.Built != "" || d.Update != "" {
		t.Errorf("the Mac: %+v", d)
	}
	ask("/Lumiere/Android/phone/Latest", "Authorization", is("phone", "Lumiere Android", `"1.7.0", Build="524000"`))
	if d := list()["phone"]; d.Update != "none" {
		t.Errorf("updated, and still told to update: %+v", d)
	}
	// Written when it changes, never on every request.
	var before, after int
	s.DB.QueryRow(`SELECT total_changes()`).Scan(&before)
	for range 5 {
		ask("/Lumiere/Android/phone/Latest", "Authorization", is("phone", "Lumiere Android", `"1.7.0", Build="524000"`))
	}
	if s.DB.QueryRow(`SELECT total_changes()`).Scan(&after); after != before {
		t.Errorf("%d writes for nothing new", after-before)
	}
}
