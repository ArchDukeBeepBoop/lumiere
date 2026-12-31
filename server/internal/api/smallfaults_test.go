package api

import (
	"context"
	"fmt"
	"io"
	"log/slog"
	"net"
	"net/http"
	"net/http/httptest"
	"os"
	"path/filepath"
	"testing"
	"time"

	"lumiere-server/internal/store"
)

// regression: a title's page waited for a drive that had stopped, ten seconds, to look for
// subtitle files beside the video.
func TestRegressionAPageDoesNotWaitForASleepingDisk(t *testing.T) {
	s, err := store.Open(filepath.Join(t.TempDir(), "data"))
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	film := filepath.Join(t.TempDir(), "film.mkv")
	os.WriteFile(film, make([]byte, 100), 0o644)
	s.DB.Exec(`INSERT INTO item (id, type, name, path, is_folder) VALUES ('film', 'Movie', 'Film', ?, 0)`, film)
	tool := filepath.Join(t.TempDir(), "ffprobe")
	os.WriteFile(tool, []byte("#!/bin/sh\nsleep 0.6\necho '{\"streams\":[{\"index\":0,\"codec_type\":\"video\",\"codec_name\":\"h264\"}]}'\n"), 0o755)
	wasTool, wasPatience := findFFprobe, diskPatience
	findFFprobe, diskPatience = func() string { return tool }, 50*time.Millisecond
	defer func() { findFFprobe, diskPatience = wasTool, wasPatience }()

	h := ItemsHandler{Store: s, Log: slog.New(slog.NewTextHandler(io.Discard, nil))}
	item, _ := s.ItemByID("film")
	began := time.Now()
	for range 2 { // the second doesn't look as well
		if got := h.fromDisk(item, nil); len(got) != 0 || time.Since(began) > 400*time.Millisecond {
			t.Fatalf("%d tracks after %v", len(got), time.Since(began))
		}
	}
	for i := 0; i < 1000; i++ { // a hot Mac takes seconds over it
		if _, busy := besideNow.Load("film"); !busy {
			break
		}
		time.Sleep(30 * time.Millisecond)
	}
	if known, _ := s.Streams("film"); len(known) != 1 {
		t.Errorf("%d tracks known afterwards, want the one that was read", len(known))
	}
	diskPatience = 5 * time.Second
	os.WriteFile(filepath.Join(filepath.Dir(film), "film.en.srt"), []byte("1\n00:00:01,000 --> 00:00:02,000\nHi\n"), 0o644)
	known, _ := s.Streams("film")
	if got := h.fromDisk(item, known); len(got) != 2 {
		t.Errorf("%d tracks with the disk awake, want the video and the new subtitle", len(got))
	}
}

// regression: the server went on answering on the address the Mac had when it started, and a
// film went on playing on a TV after sharing was turned off.
func TestRegressionSharingFollowsTheAddressAndEnds(t *testing.T) {
	free, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	port := free.Addr().(*net.TCPAddr).Port
	free.Close()
	was := farewell
	farewell = 50 * time.Millisecond
	defer func() { farewell = was }()

	here := []string{"127.0.0.1"}
	n := &Network{Port: port, Log: slog.New(slog.NewTextHandler(io.Discard, nil)), addresses: func() []string { return here },
		Handler: http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			for r.URL.Path == "/film" {
				if _, err := w.Write(make([]byte, 1000)); err != nil {
					return
				}
				w.(http.Flusher).Flush()
				time.Sleep(5 * time.Millisecond)
			}
		})}
	defer n.Apply(false)
	web := &http.Client{Transport: &http.Transport{DisableKeepAlives: true}, Timeout: 5 * time.Second}
	serves := func(ip string) bool {
		answer, err := web.Get("http://" + net.JoinHostPort(ip, fmt.Sprint(port)) + "/")
		if err == nil {
			answer.Body.Close()
		}
		return err == nil && answer.StatusCode == http.StatusOK
	}
	n.follow()
	if serves("127.0.0.1") {
		t.Fatal("serves before sharing is turned on")
	}
	n.Apply(true)
	if !serves("127.0.0.1") {
		t.Fatal("does not serve")
	}
	here = nil // the Mac is waking
	n.follow()
	if !serves("127.0.0.1") {
		t.Error("gave up an address that was gone for a moment")
	}
	here = []string{"::1"}
	n.follow()
	if !serves("::1") || serves("127.0.0.1") {
		t.Errorf("the new address: %v, the old one: %v", serves("::1"), serves("127.0.0.1"))
	}
	film, err := web.Get("http://" + net.JoinHostPort("::1", fmt.Sprint(port)) + "/film")
	if err != nil {
		t.Fatal(err)
	}
	defer film.Body.Close()
	n.Apply(false)
	began := time.Now()
	io.Copy(io.Discard, film.Body)
	if time.Since(began) > 2*time.Second {
		t.Error("the film went on after sharing was turned off")
	}
	if n.follow(); serves("::1") {
		t.Error("serves again though sharing is off")
	}
}

func TestABlockedDeviceIsNotToldWhereTheServerIs(t *testing.T) {
	old := Blocked
	defer func() { Blocked = old }()
	Blocked = func(ip string) bool { return ip == "192.168.50.19" }
	for from, want := range map[string]bool{"192.168.50.19": false, "192.168.50.28": true, "8.8.8.8": false} {
		if got := mayFind(net.ParseIP(from), "Who is JellyfinServer?"); got != want {
			t.Errorf("%s: %v, want %v", from, got, want)
		}
	}
	if mayFind(net.ParseIP("192.168.50.28"), "anything else") {
		t.Error("answers any question")
	}
}

// regression: every name ever tried at sign-in was kept until the server restarted.
func TestRegressionOldSignInTriesAreForgotten(t *testing.T) {
	th := NewThrottle()
	clock := time.Unix(1_000_000, 0)
	th.now = func() time.Time { return clock }
	r := httptest.NewRequest("POST", "/", nil)
	for i := range 1500 {
		th.Failed(r, fmt.Sprint("name", i))
	}
	clock = clock.Add(strikeWindow + time.Second)
	th.Failed(r, "someone")
	if len(th.fails) > 5 {
		t.Errorf("%d are still kept", len(th.fails))
	}
}

// regression: a title whose tags could not be kept was marked as asked about, so it was in no
// theme for good.
func TestRegressionATitleWhoseTagsWereNotKeptIsAskedAgain(t *testing.T) {
	m := newMatched(t)
	m.web.pages[tmdbAPI+"/movie/7/keywords"] = `{"keywords":[{"name":"sea"}]}`
	h := CollectionSuggestHandler{Store: m.s, DataDir: m.h.DataDir, Log: m.h.Log}
	m.do(`CREATE TRIGGER refuse BEFORE INSERT ON item_value WHEN NEW.kind = 'tag' BEGIN SELECT RAISE(ABORT, 'the disk is full'); END`)
	h.ThemeCollections(context.Background(), 5)
	if len(m.s.UntaggedTitles(5)) != 1 {
		t.Fatal("marked as asked about")
	}
	m.do(`DROP TRIGGER refuse`)
	h.ThemeCollections(context.Background(), 5)
	if tags := valueOf(t, m.s, filmID, "tag"); tags != "sea" {
		t.Errorf("its tags are %q", tags)
	}
}
