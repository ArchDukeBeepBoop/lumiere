package store

import "encoding/json"

// A nightly note of each finding's count, so the report can say what changed
// since — "3 new duplicate films since yesterday" — rather than only that
// something is wrong. Taken with the nightly backup.

const metaHealthSnapshot = "health_snapshot"

// roomMark is on the private room's part of a count, which a report for one room is compared by.
const roomMark = "|private"

// SnapshotHealth records tonight's counts.
func (s *Store) SnapshotHealth() {
	issues, err := s.Health()
	if err != nil {
		return
	}
	counts := map[string]int{}
	for _, i := range issues {
		counts[i.Kind], counts[i.Kind+roomMark] = i.Count, i.private
	}
	raw, _ := json.Marshal(counts)
	s.SetMeta(metaHealthSnapshot, string(raw))
}

// AttachSince fills each issue's Since from the last snapshot, and takes the
// first snapshot if there is none yet, so the comparison starts tonight. The room is the one
// the report was asked for.
func (s *Store) AttachSince(issues []HealthIssue, room *bool) {
	raw, err := s.Meta(metaHealthSnapshot)
	if err != nil {
		return // compared with nothing this once, and the snapshot stays
	}
	if raw == "" {
		counts := map[string]int{}
		for _, i := range issues {
			counts[i.Kind], counts[i.Kind+roomMark] = i.Count, i.private
		}
		data, _ := json.Marshal(counts)
		s.SetMeta(metaHealthSnapshot, string(data))
		return
	}
	var counts map[string]int
	if json.Unmarshal([]byte(raw), &counts) != nil {
		return
	}
	for i := range issues {
		n, ok := counts[issues[i].Kind]
		if room != nil && !ofTheWhole[issues[i].Kind] {
			// None from before the rooms were counted apart.
			private, apart := counts[issues[i].Kind+roomMark]
			if ok = ok && apart; *room {
				n = private
			} else {
				n -= private
			}
		}
		if ok {
			issues[i].Since = &n
		}
	}
}
