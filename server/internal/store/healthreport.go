package store

import "slices"

// healthSamples is how many examples each kind carries in the whole report. Enough to
// recognise the pattern; asking for one kind gives them all.
const healthSamples = 12

// HealthAsk narrows the report.
type HealthAsk struct {
	Kind string // one kind, with everything it found; "" is every kind, with a few of each
	Room *bool  // the private room's findings or the main room's; nil is both
}

// ofTheWhole are the kinds that are about the library itself, told in either room.
var ofTheWhole = map[string]bool{"LibraryShrank": true, "BackupUnusable": true, "PrivateNames": true}

// KindOff, as the key ignored, is the whole kind: no longer looked for.
const KindOff = "*"

// Health counts each kind of damage, with a few examples of each.
func (s *Store) Health() ([]HealthIssue, error) { return s.HealthFor(HealthAsk{}) }

func (s *Store) HealthFor(ask HealthAsk) ([]HealthIssue, error) {
	checks := s.healthChecks()
	if ask.Kind != "" {
		checks = slices.DeleteFunc(checks, func(c healthCheck) bool {
			// A gap is told with the strays that may fill it.
			return c.kind != ask.Kind && !(ask.Kind == "MissingEpisodes" && c.kind == "MisfiledEpisodes")
		})
	}
	asks := make([]func() (HealthIssue, error), len(checks))
	for i, c := range checks {
		asks[i] = c.ask
	}
	out, err := sideBySide(asks)
	if err != nil {
		return nil, err
	}
	of := func(kind string) int {
		return slices.IndexFunc(out, func(i HealthIssue) bool { return i.Kind == kind })
	}
	if gaps, strays := of("MissingEpisodes"), of("MisfiledEpisodes"); gaps >= 0 && strays >= 0 {
		LinkGapsToMisfiled(&out[gaps], out[strays])
	}
	if err := s.settle(out, ask.Room); err != nil {
		return nil, err
	}
	out = slices.DeleteFunc(out, func(i HealthIssue) bool {
		return ask.Kind != "" && i.Kind != ask.Kind || i.Kind == "PrivateNames" && i.Count == 0
	})
	for i := range out {
		if ask.Kind == "" && len(out[i].Samples) > healthSamples {
			out[i].Samples = out[i].Samples[:healthSamples]
		}
	}
	return out, nil
}

// settle is what every kind goes through once: what is ignored is left out, each finding is
// told by its library, and counted in its own room. A room is not known by the app until the
// server says which, and one whose libraries could not be read is not reported.
func (s *Store) settle(issues []HealthIssue, room *bool) error {
	ignored, err := s.ignored()
	if err != nil {
		return err
	}
	rooms, err := s.LibraryRooms()
	if err != nil {
		return err
	}
	var ids []string
	for i := range issues {
		issue := &issues[i]
		if ignored[issue.Kind][KindOff] {
			issue.Off, issue.Samples = true, []HealthSample{}
		}
		issue.Samples = slices.DeleteFunc(issue.Samples, func(f HealthSample) bool { return ignored[issue.Kind][f.ID] })
		for _, f := range issue.Samples {
			ids = append(ids, f.ID)
		}
	}
	places, err := s.places(ids)
	if err != nil {
		return err
	}
	for i := range issues {
		issue, here := &issues[i], 0
		kept := []HealthSample{}
		for _, f := range issue.Samples {
			n := max(1, f.Of)
			issue.Count += n
			private := false
			if !ofTheWhole[issue.Kind] {
				at, known := places[f.ID]
				if private, _ = rooms.Room(at.folder); !known {
					private = rooms.HasPrivate
				}
				if f.Library = at.folder; rooms.View[at.folder] != "" {
					f.Library = rooms.View[at.folder]
				}
				if f.Path == "" {
					f.Path = at.path
				}
			}
			if private {
				issue.private += n
			}
			if room == nil || ofTheWhole[issue.Kind] || private == *room {
				here += n
				kept = append(kept, f)
			}
		}
		issue.Samples = kept
		if room != nil {
			issue.Here = &here
		}
	}
	return nil
}

type whereabouts struct{ folder, path string }

// places is the library folder each title is in, by its show where it has none of its own,
// and its file.
func (s *Store) places(ids []string) (map[string]whereabouts, error) {
	out := map[string]whereabouts{}
	for batch := range slices.Chunk(ids, 500) {
		args := make([]any, len(batch))
		for i, id := range batch {
			args[i] = id
		}
		rows, err := s.DB.Query(`SELECT i.id, COALESCE(i.library_id,
			(SELECT s.library_id FROM item s WHERE s.id = i.series_id), ''), COALESCE(i.path, '')
			FROM item i WHERE i.id IN (`+placeholders(len(batch))+`)`, args...)
		if err != nil {
			return nil, err
		}
		for rows.Next() {
			var id string
			var at whereabouts
			if err := rows.Scan(&id, &at.folder, &at.path); err != nil {
				rows.Close()
				return nil, err
			}
			out[id] = at
		}
		if err := rows.Err(); err != nil {
			return nil, err
		}
		rows.Close()
	}
	return out, nil
}
