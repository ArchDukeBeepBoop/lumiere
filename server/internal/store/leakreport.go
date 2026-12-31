package store

import (
	"encoding/json"
	"fmt"
	"time"
)

const metaLeakReport = "leak_report"

// LeakReport is what the nightly look for the private room's names outside it came to: how many
// and where, never which. See internal/leaks.
type LeakReport struct {
	At     time.Time
	Names  int // looked for
	Unread int // files that could not be looked through
	Found  []Leak
}

// Leak is names found in one place on one night.
type Leak struct {
	At     time.Time
	Place  string
	Names  int
	Hidden bool // written over with stars
}

// leaksTold is how long a finding stays in Library Health: those in a log are written over the
// same night, so by the next there is nothing left to find.
const leaksTold = 7 * 24 * time.Hour

func (s *Store) LeakReport() (LeakReport, error) {
	var r LeakReport
	raw, err := s.Meta(metaLeakReport)
	if err != nil || raw == "" {
		return r, err
	}
	return r, json.Unmarshal([]byte(raw), &r)
}

// SaveLeakReport keeps tonight's, with what the last week's found.
func (s *Store) SaveLeakReport(r LeakReport) error {
	before, err := s.LeakReport()
	if err != nil {
		return err
	}
	again := map[string]bool{}
	for _, l := range r.Found {
		again[l.Place] = !l.Hidden
	}
	for _, l := range before.Found {
		// Still there tonight is one finding, not two.
		if r.At.Sub(l.At) < leaksTold && !(again[l.Place] && !l.Hidden) {
			r.Found = append(r.Found, l)
		}
	}
	raw, err := json.Marshal(r)
	if err != nil {
		return err
	}
	return s.SetMeta(metaLeakReport, string(raw))
}

// leakIssue is left out of the report when nothing was found, unlike the other kinds: a row
// saying so would tell anyone in Settings that there is something to look for.
func (s *Store) leakIssue() (HealthIssue, error) {
	issue := HealthIssue{Kind: "PrivateNames", Samples: []HealthSample{}}
	r, err := s.LeakReport()
	if err != nil {
		return issue, err
	}
	for i, l := range r.Found {
		names := "names"
		if l.Names == 1 {
			names = "name"
		}
		text := fmt.Sprintf("%d %s in %s, %s", l.Names, names, l.Place, l.At.Local().Format("2 January"))
		if l.Hidden {
			text += ", now written over"
		}
		issue.Samples = append(issue.Samples, HealthSample{ID: fmt.Sprintf("leak-%d", i), Name: text})
	}
	return issue, nil
}
