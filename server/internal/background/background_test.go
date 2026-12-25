package background

import (
	"bytes"
	"log/slog"
	"strings"
	"sync"
	"testing"
	"time"
)

type lockedBuffer struct {
	mu sync.Mutex
	b  bytes.Buffer
}

func (l *lockedBuffer) Write(p []byte) (int, error) {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.b.Write(p)
}

func (l *lockedBuffer) String() string {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.b.String()
}

func TestAPanicInBackgroundWorkIsLoggedAndSurvived(t *testing.T) {
	var out lockedBuffer
	SetLogger(slog.New(slog.NewTextHandler(&out, nil)))
	before := Panics()
	done := make(chan struct{})
	Go("scanner", func() {
		defer close(done)
		var m map[string]int
		m["boom"]++ // the nil-map write that used to end the process
	})
	<-done
	// The recover runs after close, and logs last: wait for the line itself,
	// since a busy Mac takes longer than any fixed pause.
	for end := time.Now().Add(10 * time.Second); out.String() == "" && time.Now().Before(end); {
		time.Sleep(time.Millisecond)
	}
	if Panics() != before+1 {
		t.Fatalf("panics %d, want %d", Panics(), before+1)
	}
	got := out.String()
	if !strings.Contains(got, "work=scanner") || !strings.Contains(got, "assignment to entry in nil map") ||
		!strings.Contains(got, "background_test.go") {
		t.Errorf("the log should name the work, the panic and where: %s", got)
	}
}

func TestSleepEndsAtShutdown(t *testing.T) {
	if !Sleep(time.Millisecond) {
		t.Fatal("a short sleep before shutdown reported stopping")
	}
	result := make(chan bool)
	go func() { result <- Sleep(time.Hour) }()
	Stop()
	select {
	case ok := <-result:
		if ok || !Stopping() {
			t.Error("an hour's sleep was not ended by Stop")
		}
	case <-time.After(time.Second):
		t.Fatal("Sleep did not return after Stop")
	}
}
