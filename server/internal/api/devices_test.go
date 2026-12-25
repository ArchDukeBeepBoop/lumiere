package api

import (
	"encoding/json"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"testing"

	"lumiere-server/internal/store"
)

// A token that has been somewhere it shouldn't is replaced with no password asked,
// and the old one then stops at once. Another device's sign-in is left alone.
func TestSignInIsRenewedAndTheOldOneEnds(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	s.DB.Exec(`INSERT INTO account (id, username, updated_at) VALUES ('me', 'me', '2026-01-01')`)
	for _, token := range []string{"old", "tv"} {
		if err := s.IssueToken(token, "me", store.SessionInfo{Device: token}); err != nil {
			t.Fatal(err)
		}
	}
	h := AuthHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /Lumiere/Devices", h.Devices)
	mux.HandleFunc("DELETE /Lumiere/Devices/{id}", h.SignOutDevice)
	mux.HandleFunc("POST /Lumiere/Devices/Renew", h.RenewSignIn)
	guarded := Auth{Store: s}.RequireAuth(mux)
	ask := func(token, method, path string) *httptest.ResponseRecorder {
		req := httptest.NewRequest(method, path, nil)
		req.Header.Set("X-Emby-Token", token)
		rec := httptest.NewRecorder()
		guarded.ServeHTTP(rec, req)
		return rec
	}
	if rec := ask("nobody", "POST", "/Lumiere/Devices/Renew"); rec.Code != http.StatusUnauthorized {
		t.Fatalf("a stranger was given a token: %d", rec.Code)
	}
	var made struct{ AccessToken string }
	rec := ask("old", "POST", "/Lumiere/Devices/Renew")
	json.Unmarshal(rec.Body.Bytes(), &made)
	if rec.Code != 200 || made.AccessToken == "" || made.AccessToken == "old" {
		t.Fatalf("renew: %d %s", rec.Code, rec.Body)
	}
	// Not before the device says so: the answer may never have reached it.
	if rec := ask("old", "GET", "/Lumiere/Devices"); rec.Code != 200 {
		t.Fatalf("the old one ended too soon: %d", rec.Code)
	}
	if rec := ask(made.AccessToken, "DELETE", "/Lumiere/Devices/"+store.HashToken("old")[:16]); rec.Code != http.StatusNoContent {
		t.Fatalf("ending the old one: %d", rec.Code)
	}
	for token, want := range map[string]int{"old": 401, made.AccessToken: 200, "tv": 200} {
		if rec := ask(token, "GET", "/Lumiere/Devices"); rec.Code != want {
			t.Errorf("a token answers %d, want %d", rec.Code, want)
		}
	}
}
