package main

import (
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"reflect"
	"strings"
	"testing"

	"lumiere-server/internal/schedule"
	"lumiere-server/internal/store"
)

// regression: settings that could not be read were answered as if none had ever been chosen,
// and changing one of the server's then wrote the defaults over all the others.
func TestRegressionSettingsThatCannotBeReadAreNotTheDefaults(t *testing.T) {
	s, err := store.Open(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	defer s.Close()
	quiet := slog.New(slog.NewTextHandler(io.Discard, nil))
	mux := http.NewServeMux()
	registerSettings(mux, s, &schedule.Keeper{Store: s, Log: quiet}, quiet)
	ask := func(method, path, body string, want int) string {
		t.Helper()
		w := httptest.NewRecorder()
		mux.ServeHTTP(w, httptest.NewRequest(method, path, strings.NewReader(body)))
		if w.Code != want {
			t.Errorf("%s %s answered %d %.80s, want %d", method, path, w.Code, w.Body, want)
		}
		return w.Body.String()
	}
	do := func(q string) {
		t.Helper()
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	chosen, err := s.ReadSettings()
	if err != nil {
		t.Fatal(err)
	}
	chosen.AutoCollections = !chosen.AutoCollections
	if chosen, err = s.SetSettings(chosen); err != nil {
		t.Fatal(err)
	}
	ask("POST", "/Lumiere/ClientSettings", `{"cards":"ticket"}`, http.StatusNoContent)

	do(`ALTER TABLE meta RENAME TO away`)
	ask("GET", "/Lumiere/ClientSettings", "", http.StatusInternalServerError)
	ask("POST", "/Lumiere/Server", `{}`, http.StatusInternalServerError)
	do(`ALTER TABLE away RENAME TO meta`)

	if got := ask("GET", "/Lumiere/ClientSettings", "", http.StatusOK); got != `{"cards":"ticket"}` {
		t.Errorf("the app's settings are %s", got)
	}
	ask("POST", "/Lumiere/Server", `{}`, http.StatusOK)
	if got, err := s.ReadSettings(); !reflect.DeepEqual(got, chosen) || err != nil {
		t.Errorf("changing nothing made them %+v, want %+v", got, chosen)
	}
}
