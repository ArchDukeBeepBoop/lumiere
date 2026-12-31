package store

import (
	"errors"
	"fmt"
	"sort"
	"strings"
	"sync"
)

// Library health: the kinds of damage every past cleanup was about, counted
// so the owner can see them rather than finding them one tile at a time.

// HealthIssue is one kind of problem: how many, and a few to look at.
type HealthIssue struct {
	Kind    string
	Count   int
	Samples []HealthSample
	// Here is the count in the room that asked. Nil for one that named none.
	Here *int `json:",omitempty"`
	// Since is the count at last night's snapshot, when there is one — so a
	// finding can say "3 new since yesterday". See SnapshotHealth.
	Since *int `json:",omitempty"`
	// Off is a kind no longer looked for. See KindOff.
	Off bool `json:",omitempty"`

	private int // how much of Count is the private room's
}

// HealthSample is one affected item. Parts, where present, are its pieces
// that can be dealt with one at a time — a show's seasons, for missing
// episodes.
type HealthSample struct {
	ID, Name, Path string
	Parts          []HealthPart `json:",omitempty"`
	// Why a file could not be read: "empty" for a download that never finished.
	Why string `json:",omitempty"`
	// Library is the view the sample belongs to. See settle.
	Library string `json:",omitempty"`
	// Of is how many it stands for, where that is not one: a show's missing episodes.
	Of int `json:",omitempty"`
}

// HealthPart is one piece of a sample.
type HealthPart struct {
	ID, Name string
	// File is what tells one copy from another, where the choice is between copies.
	File *CopyDetails `json:",omitempty"`
}

// unreadable is a file ffprobe found no duration in: empty, truncated or not video.
// The all-zero download is one of these.
const unreadable = `COALESCE(runtime_ticks, 0) = 0 AND NOT EXISTS (
	SELECT 1 FROM stream st WHERE st.item_id = item.id)`

type healthCheck struct {
	kind string
	ask  func() (HealthIssue, error)
}

// healthChecks is every kind looked for, in the order reported. Each gives all it finds.
func (s *Store) healthChecks() []healthCheck {
	checks := []struct{ kind, where string }{
		// A show with nothing under it: drawn as a poster that opens on nothing.
		{"EmptySeries", `type = 'Series' AND NOT EXISTS (
			SELECT 1 FROM item e WHERE e.series_id = item.id AND e.type = 'Episode')`},
		// A file with no picture of its own and none taken from it yet.
		{"MissingArtwork", `type IN ('Movie','Episode','Video') AND is_folder = 0
			AND extra_type IS NULL AND NOT EXISTS (
			SELECT 1 FROM image g WHERE g.item_id = item.id AND g.kind = 'Primary')`},
		{"Unreadable", `type IN ('Movie','Episode','Video') AND is_folder = 0 AND ` + unreadable},
		// One that plays, with part of it never written. See scanner/wholefiles.go.
		{"Incomplete", `type IN ('Movie','Episode','Video') AND is_folder = 0
			AND COALESCE(missing, '') <> '' AND NOT (` + unreadable + `)`},
		// Collections: empty, twice over, or pointing at titles that are gone.
		{"EmptyCollections", `type = 'BoxSet' AND NOT EXISTS (
			SELECT 1 FROM link l WHERE l.parent_id = item.id)`},
		{"CollectionsWithGoneTitles", `type = 'BoxSet' AND EXISTS (
			SELECT 1 FROM link l WHERE l.parent_id = item.id
			AND NOT EXISTS (SELECT 1 FROM item c WHERE c.id = l.child_id))`},
	}
	var all []healthCheck
	for _, c := range checks {
		all = append(all, healthCheck{c.kind, func() (HealthIssue, error) { return s.healthIssue(c.kind, c.where) }})
	}
	return append(all,
		healthCheck{"UnnamedEpisodes", s.unnamedEpisodes},
		healthCheck{"DuplicateFilms", s.duplicateFilms},
		healthCheck{"DuplicateCopies", s.duplicateCopies},
		healthCheck{"DuplicateEpisodes", s.duplicateEpisodes},
		healthCheck{"UnplacedExtras", s.unplacedExtras},
		healthCheck{"MismatchedShows", s.mismatchedShows},
		healthCheck{"DuplicateCollections", s.duplicateCollections},
		healthCheck{"MissingEpisodes", s.missingEpisodes},
		healthCheck{"MisfiledEpisodes", s.misfiledEpisodes},
		healthCheck{"OrderSuggestions", s.orderSuggestions},
		healthCheck{"UnlistedEpisodes", s.unlistedEpisodes},
		healthCheck{"UnplacedFiles", s.unplacedFiles},
		healthCheck{"PrivateNames", s.leakIssue},
		healthCheck{"LibraryShrank", s.driftIssue},
		healthCheck{"BackupUnusable", s.restoreIssue})
}

func (s *Store) healthIssue(kind, where string) (HealthIssue, error) {
	issue := HealthIssue{Kind: kind, Samples: []HealthSample{}}
	// One pass: the matches are few, and counting them in a second query ran
	// every check's subqueries twice.
	rows, err := s.DB.Query(`
		SELECT id, name, COALESCE(path, ''), CASE WHEN EXISTS (SELECT 1 FROM item_value v
		       WHERE v.item_id = item.id AND v.kind = 'streams:failed' AND v.value = 'empty')
		       THEN 'empty' ELSE COALESCE(missing, '') END
		FROM item WHERE ` + where + `
		ORDER BY date_created DESC`)
	if err != nil {
		return issue, err
	}
	defer rows.Close()
	for rows.Next() {
		var sample HealthSample
		if err := rows.Scan(&sample.ID, &sample.Name, &sample.Path, &sample.Why); err != nil {
			return issue, err
		}
		issue.Samples = append(issue.Samples, sample)
	}
	return issue, rows.Err()
}

// unnamedEpisodes are episodes still wearing their filename — the naming
// pass found no listing for them. Judged in Go by the same rule MergeTwins
// uses, since "looks like a filename" is not something SQL can say.
func (s *Store) unnamedEpisodes() (HealthIssue, error) {
	issue := HealthIssue{Kind: "UnnamedEpisodes", Samples: []HealthSample{}}
	// Names only, unsorted: forty thousand episodes sorted by date with their
	// paths, to keep a few hundred, was a large part of a report that runs
	// after every sync. The matches are sorted here, and settle fetches the
	// paths.
	rows, err := s.DB.Query(`SELECT id, name, COALESCE(date_created, '') FROM item
		WHERE type = 'Episode' AND extra_type IS NULL`)
	if err != nil {
		return issue, err
	}
	type match struct{ id, name, created string }
	var found []match
	for rows.Next() {
		var m match
		if err := rows.Scan(&m.id, &m.name, &m.created); err != nil {
			rows.Close()
			return issue, err
		}
		if looksUnnamed(m.name) {
			found = append(found, m)
		}
	}
	rows.Close()
	sort.Slice(found, func(i, j int) bool { return found[i].created > found[j].created })
	for _, m := range found {
		issue.Samples = append(issue.Samples, HealthSample{ID: m.id, Name: m.name})
	}
	return issue, rows.Err()
}

// LinkGapsToMisfiled notes, on a show's missing-episode line, that it also
// has misfiled files — usually the same episodes, filed one season over. A
// gap that is really a stray is a move, not a download. Pure.
func LinkGapsToMisfiled(gaps *HealthIssue, misfiled HealthIssue) {
	strays := map[string]int{}
	for _, m := range misfiled.Samples {
		series, _, _ := strings.Cut(m.Name, " — ")
		strays[series]++
	}
	for i, g := range gaps.Samples {
		series, _, _ := strings.Cut(g.Name, " — ")
		if n := strays[series]; n > 0 {
			gaps.Samples[i].Name = fmt.Sprintf("%s (%d misfiled file%s may be these)",
				g.Name, n, map[bool]string{true: "", false: "s"}[n == 1])
		}
	}
}

// healthAtOnce is how many checks read at a time: one after another they took
// seven seconds on a quiet machine and seventeen on a busy one.
const healthAtOnce = 3

// sideBySide asks each question, a few at a time, and keeps the answers in the
// order asked. One that fails fails the report: a missing count is not a zero.
func sideBySide(asks []func() (HealthIssue, error)) ([]HealthIssue, error) {
	out := make([]HealthIssue, len(asks))
	errs := make([]error, len(asks))
	slots := make(chan struct{}, healthAtOnce)
	var wg sync.WaitGroup
	for i, ask := range asks {
		wg.Add(1)
		slots <- struct{}{}
		go func() {
			defer func() { <-slots; wg.Done() }()
			out[i], errs[i] = ask()
		}()
	}
	wg.Wait()
	return out, errors.Join(errs...)
}
