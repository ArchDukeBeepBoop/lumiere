package handoff

import (
	"testing"
	"time"
)

const soon = 2 * time.Second

// waitUntil asks until it is so: the other side is a goroutine.
func waitUntil(t *testing.T, what string, so func() bool) {
	t.Helper()
	for end := time.Now().Add(soon); time.Now().Before(end); time.Sleep(time.Millisecond) {
		if so() {
			return
		}
	}
	t.Fatal(what)
}

func TestWhatIsSentArrivesAtOnceAndTheSenderHearsOfIt(t *testing.T) {
	d := New()
	came := make(chan *Offer, 1)
	go func() { came <- d.Listen("tv", "tv", "", soon, nil) }()
	waitUntil(t, "the TV is never seen as open", func() bool { open, kind := d.Open("tv"); return open && kind == "tv" })
	taken := make(chan bool, 1)
	go func() { taken <- d.Send("tv", Offer{Item: "film", Position: 61.5, From: "Phone"}, soon, nil) }()
	o := <-came
	if o == nil || o.Item != "film" || o.Position != 61.5 || o.From != "Phone" {
		t.Fatalf("arrived: %+v", o)
	}
	if !d.Answer("tv", o.ID, true) || !<-taken {
		t.Error("the sender was not told that it was taken")
	}
	if d.Listen("tv", "tv", "", 0, nil) != nil {
		t.Error("it arrives a second time")
	}
}

func TestADeviceThatIsShutFindsItOnOpening(t *testing.T) {
	d := New()
	at := time.Now()
	d.now = func() time.Time { return at }
	if d.Send("tv", Offer{Item: "film"}, 0, nil) {
		t.Error("nobody took it")
	}
	if open, _ := d.Open("tv"); open {
		t.Error("it is not open")
	}
	at = at.Add(Kept - time.Second)
	o := d.Listen("tv", "tv", "", 0, nil)
	if o == nil {
		t.Fatal("it did not wait")
	}
	// Asked about there, it is not sent again and again; lost on the way, it is.
	if d.Listen("tv", "tv", o.ID, 0, nil) != nil || d.Listen("tv", "tv", "", 0, nil) == nil {
		t.Error("seen and not answered")
	}
	if d.Listen("phone", "phone", "", 0, nil) != nil {
		t.Error("another device was given it")
	}
	at = at.Add(time.Second)
	if d.Listen("tv", "tv", "", 0, nil) != nil {
		t.Error("it waits for ever")
	}
}

func TestTurnedAwayIsNotTaken(t *testing.T) {
	d := New()
	taken := make(chan bool, 1)
	go func() { taken <- d.Send("tv", Offer{Item: "one"}, soon, nil) }()
	o := d.Listen("tv", "tv", "", soon, nil)
	if d.Answer("phone", o.ID, true) || d.Answer("tv", "other", true) {
		t.Error("answered for another")
	}
	d.Answer("tv", o.ID, false)
	if <-taken {
		t.Error("turned away, and said to be taken")
	}
	// The newest is what is meant.
	go func() { taken <- d.Send("tv", Offer{Item: "two"}, soon, nil) }()
	waitUntil(t, "two never came", func() bool { o = d.Listen("tv", "tv", "", 0, nil); return o != nil })
	d.Send("tv", Offer{Item: "three"}, 0, nil)
	if <-taken {
		t.Error("the one replaced was not taken")
	}
	if o = d.Listen("tv", "tv", o.ID, 0, nil); o == nil || o.Item != "three" {
		t.Errorf("newest: %+v", o)
	}
}
