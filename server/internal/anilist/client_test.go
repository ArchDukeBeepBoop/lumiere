package anilist

import (
	"context"
	"net/http"
	"net/http/httptest"
	"sync/atomic"
	"testing"
	"time"
)

func TestADroppedConnectionIsTriedAgain(t *testing.T) {
	var calls atomic.Int32
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		if calls.Add(1) == 1 {
			conn, _, _ := w.(http.Hijacker).Hijack()
			conn.Close()
			return
		}
		w.Write([]byte(`{"data":{"Page":{"media":[{"id":20593,"format":"TV","title":{"romaji":"Hanamonogatari"}}]}}}`))
	}))
	defer srv.Close()
	c := &Client{HTTP: srv.Client(), Endpoint: srv.URL, Pace: time.Millisecond}
	nodes, err := c.Fetch(context.Background(), []int{20593})
	if err != nil || len(nodes) != 1 || nodes[0].Banner != NoBanner {
		t.Fatalf("after one dropped connection: %v %+v", err, nodes)
	}
}

// regression: an answer with nothing in it was read as "not on AniList", for all fifty titles
// asked about.
func TestRegressionAnAnswerWithNothingInItIsAnError(t *testing.T) {
	var body string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) { w.Write([]byte(body)) }))
	defer srv.Close()
	c := &Client{HTTP: srv.Client(), Endpoint: srv.URL, Pace: time.Millisecond}
	media := `{"media":[{"id":1,"format":"TV","title":{"romaji":"One"}}]}`
	for answer, want := range map[string]int{
		`{"data":null}`: -1, `{}`: -1, `{"data":{"Page":null}}`: -1, `{"data":{"Page":null},"errors":[{"message":"Too busy"}]}`: -1,
		`{"data":{"Page":{"media":[]}}}`: 0, `{"data":{"Page":` + media + `}}`: 1,
		`{"data":{"Page":` + media + `},"errors":[{"message":"One field failed"}]}`: 1,
	} {
		body = answer
		nodes, err := c.Fetch(context.Background(), []int{1})
		if (err != nil) != (want < 0) || (err == nil && len(nodes) != want) {
			t.Errorf("%s: %d entries, %v", answer, len(nodes), err)
		}
	}
}

func TestAWaitForAniListEndsWithTheServer(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Retry-After", "60")
		w.WriteHeader(http.StatusTooManyRequests)
	}))
	defer srv.Close()
	ctx, cancel := context.WithTimeout(context.Background(), 100*time.Millisecond)
	defer cancel()
	began := time.Now()
	c := &Client{HTTP: srv.Client(), Endpoint: srv.URL, Pace: time.Millisecond}
	if _, err := c.Fetch(ctx, []int{1}); err == nil || time.Since(began) > 5*time.Second {
		t.Errorf("%v after %v", err, time.Since(began))
	}
}
