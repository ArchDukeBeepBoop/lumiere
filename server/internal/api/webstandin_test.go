package api

import (
	"io"
	"net/http"
	"strings"
	"testing"
)

// webSays stands in for the whole web until the test ends: what each address answers, "" for
// a 404. A nil map is a web that is down.
type webSays struct {
	pages map[string]string
	moved map[string]string // redirects
	asked []string
}

func (w *webSays) RoundTrip(r *http.Request) (*http.Response, error) {
	at := r.URL.Host + r.URL.Path
	w.asked = append(w.asked, at)
	answer := &http.Response{StatusCode: http.StatusOK, Header: http.Header{}, Request: r}
	body := w.pages[at]
	switch {
	case w.pages == nil:
		answer.StatusCode = http.StatusServiceUnavailable
	case w.moved[at] != "":
		answer.StatusCode = http.StatusFound
		answer.Header.Set("Location", w.moved[at])
	case body == "":
		answer.StatusCode = http.StatusNotFound
	}
	answer.Status = http.StatusText(answer.StatusCode)
	answer.Body = io.NopCloser(strings.NewReader(body))
	return answer, nil
}

func standInForTheWeb(t *testing.T, pages map[string]string) *webSays {
	t.Helper()
	w := &webSays{pages: pages, moved: map[string]string{}}
	was := http.DefaultTransport
	http.DefaultTransport = w
	t.Cleanup(func() { http.DefaultTransport = was })
	return w
}
