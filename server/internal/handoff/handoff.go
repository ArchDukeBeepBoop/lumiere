// Package handoff moves what is playing from one device to another of the same
// account: the title and the second, held in memory only and for a few minutes.
package handoff

import (
	"strconv"
	"sync"
	"time"
)

// Offer is one title sent to a device, waiting to be taken there. From and Kind
// are the name and the sort of the device it comes from.
type Offer struct {
	ID       string  `json:"Id"`
	Item     string  `json:"Item"`
	Position float64 `json:"Position"`
	From     string  `json:"From"`
	Kind     string  `json:"Kind"`
}

// Kept is how long an offer waits: long enough to turn a projector on, and too
// short to surprise anyone the next day.
const Kept = 10 * time.Minute

// gap outlasts the moment between two of a device's held requests.
const gap = 5 * time.Second

type place struct {
	offer     *Offer
	at        time.Time
	taken     bool
	listeners int
	heard     time.Time
	kind      string
}

// Desk holds what was sent. The newest offer to a device replaces the one before.
type Desk struct {
	mu     sync.Mutex
	places map[string]*place
	// moved is closed, and made anew, whenever anything here changes.
	moved chan struct{}
	last  int
	now   func() time.Time
}

func New() *Desk {
	return &Desk{places: map[string]*place{}, moved: make(chan struct{}), now: time.Now}
}

// at is the place of a device, made if it is new. Called with the lock held.
func (d *Desk) at(device string) *place {
	p := d.places[device]
	if p == nil {
		p = &place{}
		d.places[device] = p
	}
	if p.offer != nil && d.now().Sub(p.at) >= Kept {
		p.offer = nil
	}
	return p
}

func (d *Desk) stir() {
	close(d.moved)
	d.moved = make(chan struct{})
}

// Listen holds until an offer other than the one already seen is there for the
// device, or until the time is up. An offer stays until it is answered: a device
// that went away as it was sent hears of it again.
func (d *Desk) Listen(device, kind, seen string, wait time.Duration, gone <-chan struct{}) *Offer {
	d.mu.Lock()
	p := d.at(device)
	p.listeners++
	p.kind = kind
	d.mu.Unlock()
	defer func() {
		d.mu.Lock()
		p.listeners--
		p.heard = d.now()
		d.mu.Unlock()
	}()
	var found *Offer
	d.until(wait, gone, func() bool {
		if o := d.at(device).offer; o != nil && o.ID != seen {
			copied := *o
			found = &copied
		}
		return found != nil
	})
	return found
}

// Send leaves an offer for the device and holds until it is taken there, turned
// away, or the time is up.
func (d *Desk) Send(device string, o Offer, wait time.Duration, gone <-chan struct{}) (taken bool) {
	d.mu.Lock()
	d.last++
	o.ID = strconv.FormatInt(d.now().UnixNano(), 36) + "-" + strconv.Itoa(d.last)
	p := d.at(device)
	p.offer, p.at, p.taken = &o, d.now(), false
	d.stir()
	d.mu.Unlock()
	d.until(wait, gone, func() bool {
		if p := d.at(device); p.offer == nil || p.offer.ID != o.ID {
			taken = p.offer == nil && p.taken
			return true
		}
		return false
	})
	return taken
}

// Answer ends an offer: taken, or turned away. False when it had gone already.
func (d *Desk) Answer(device, id string, taken bool) bool {
	d.mu.Lock()
	defer d.mu.Unlock()
	p := d.at(device)
	if p.offer == nil || p.offer.ID != id {
		return false
	}
	p.offer, p.taken = nil, taken
	d.stir()
	return true
}

// Open says whether Lumiere is on the device's screen, and what sort of device it
// last said it was.
func (d *Desk) Open(device string) (open bool, kind string) {
	d.mu.Lock()
	defer d.mu.Unlock()
	p := d.places[device]
	if p == nil {
		return false, ""
	}
	return p.listeners > 0 || d.now().Sub(p.heard) < gap, p.kind
}

// until asks ready, with the lock held, now and after every change.
func (d *Desk) until(wait time.Duration, gone <-chan struct{}, ready func() bool) {
	timer := time.NewTimer(wait)
	defer timer.Stop()
	for {
		d.mu.Lock()
		done, moved := ready(), d.moved
		d.mu.Unlock()
		if done {
			return
		}
		select {
		case <-moved:
		case <-timer.C:
			return
		case <-gone:
			return
		}
	}
}
