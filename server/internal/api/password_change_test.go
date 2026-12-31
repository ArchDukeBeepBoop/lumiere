package api

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"path/filepath"
	"strings"
	"testing"

	"lumiere-server/internal/store"
)

// regression: a new password left every device signed in, the lost phone it was changed for
// among them.
func TestRegressionANewPasswordCanSignTheOtherDevicesOut(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	old, _ := hashPassword("the old one")
	s.DB.Exec(`INSERT INTO account (id, username, password_hash, updated_at) VALUES ('me', 'me', ?, '2026-01-01'), ('you', 'you', 'x', '2026-01-01')`, old)
	for token, who := range map[string]string{"mac": "me", "phone": "me", "tv": "me", "theirs": "you"} {
		if err := s.IssueToken(token, who, store.SessionInfo{Device: token}); err != nil {
			t.Fatal(err)
		}
	}
	h := AuthHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	change := func(body string) (int, string) {
		req := httptest.NewRequest("POST", "/Lumiere/Account/Password", strings.NewReader(body))
		req.Header.Set("X-Emby-Token", "mac")
		rec := httptest.NewRecorder()
		Auth{Store: s}.RequireAuth(http.HandlerFunc(h.ChangePassword)).ServeHTTP(rec, req)
		return rec.Code, rec.Body.String()
	}
	signedIn := func() string {
		in := []string{}
		for _, token := range []string{"mac", "phone", "tv", "theirs"} {
			if _, err := s.LookupToken(token); err == nil {
				in = append(in, token)
			}
		}
		return strings.Join(in, " ")
	}
	// The wrong password signs nobody out, and an app that does not ask is not surprised.
	if code, _ := change(`{"Current":"a guess","New":"the new one","SignOutOthers":true}`); code != 403 || signedIn() != "mac phone tv theirs" {
		t.Errorf("a wrong password: %d, left %s", code, signedIn())
	}
	if code, _ := change(`{"Current":"the old one","New":"the new one"}`); code != 200 || signedIn() != "mac phone tv theirs" {
		t.Errorf("not asked for: %d, left %s", code, signedIn())
	}
	code, body := change(`{"Current":"the new one","New":"a newer one","SignOutOthers":true}`)
	if code != 200 || !strings.Contains(body, `"SignedOut":2`) || signedIn() != "mac theirs" {
		t.Errorf("asked for: %d %s, left %s", code, body, signedIn())
	}
}
