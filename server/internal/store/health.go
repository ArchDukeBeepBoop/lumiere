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
	// Since is the count at last night's snapshot, when there is one — so a
	// finding can say "3 new since yesterday". See SnapshotHealth.
	Since *int `json:",omitempty"`
}

// HealthSample is one affected item. Parts, where present, are its pieces
// that can be dealt with one at a time — a show's seasons, for missing
// episodes.
type HealthSample struct {
	ID, Name, Path string
	Parts          []HealthPart `json:",omitempty"`
	// Library is the view the sample belongs to. See tagLibraries.
	Library string `json:",omitempty"`
}

// HealthPart is one piece of a sample.
type HealthPart struct {
	ID, Name string
}

// healthSamples is how many examples each kind carries. Enough to recognise
// the pattern; the count says how far it goes.
const healthSamples = 12

// Health counts each kind of damage.
func (s *Store) Health() ([]HealthIssue, error) {
	checks := []struct{ kind, where string }{
		// A show with nothing under it: drawn as a poster that opens on nothing.
		{"EmptySeries", `type = 'Series' AND NOT EXISTS (
			SELECT 1 FROM item e WHERE e.series_id = item.id AND e.type = 'Episode')`},
		// A file with no picture of its own and none taken from it yet.
		{"MissingArtwork", `type IN ('Movie','Episode','Video') AND is_folder = 0
			AND extra_type IS NULL AND NOT EXISTS (
			SELECT 1 FROM image g WHERE g.item_id = item.id AND g.kind = 'Primary')`},
		// A file ffprobe found no duration in: empty, truncated or not video.
		// The all-zero download is one of these.
		{"Unreadable", `type IN ('Movie','Episode','Video') AND is_folder = 0
			AND COALESCE(runtime_ticks, 0) = 0 AND NOT EXISTS (
			SELECT 1 FROM stream st WHERE st.item_id = item.id)`},
		// Collections: empty, twice over, or pointing at titles that are gone.
		{"EmptyCollections", `type = 'BoxSet' AND NOT EXISTS (
			SELECT 1 FROM link l WHERE l.parent_id = item.id)`},
		{"CollectionsWithGoneTitles", `type = 'BoxSet' AND EXISTS (
			SELECT 1 FROM link l WHERE l.parent_id = item.id
			AND NOT EXISTS (SELECT 1 FROM item c WHERE c.id = l.child_id))`},
	}
	asks := []func() (HealthIssue, error){}
	for _, c := range checks {
		asks = append(asks, func() (HealthIssue, error) { return s.healthIssue(c.kind, c.where) })
	}
	asks = append(asks, s.unnamedEpisodes, s.duplicateFilms, s.duplicateCopies, s.unplacedExtras,
		s.mismatchedShows, s.duplicateCollections)
	gapsAt := len(asks)
	asks = append(asks, s.missingEpisodes, s.misfiledEpisodes, s.orderSuggestions, s.unlistedEpisodes, s.unplacedFiles)
	out, err := sideBySide(asks)
	if err != nil {
		return nil, err
	}
	LinkGapsToMisfiled(&out[gapsAt], out[gapsAt+1])
	out = append(out, s.driftIssue(), s.restoreIssue())
	s.tagLibraries(out)
	return out, nil
}

func (s *Store) healthIssue(kind, where string) (HealthIssue, error) {
	issue := HealthIssue{Kind: kind, Samples: []HealthSample{}}
	// One pass: the matches are few, and counting them in a second query ran
	// every check's subqueries twice.
	rows, err := s.DB.Query(`
		SELECT id, name, COALESCE(path, '') FROM item WHERE ` + where + `
		ORDER BY date_created DESC`)
	if err != nil {
		return issue, err
	}
	defer rows.Close()
	for rows.Next() {
		var sample HealthSample
		if err := rows.Scan(&sample.ID, &sample.Name, &sample.Path); err != nil {
			return issue, err
		}
		issue.Count++
		if len(issue.Samples) < healthSamples {
			issue.Samples = append(issue.Samples, sample)
		}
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
	// after every sync. The matches are sorted here, and only the samples
	// fetch a path.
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
	issue.Count = len(found)
	for _, m := range found[:min(len(found), healthSamples)] {
		sample := HealthSample{ID: m.id, Name: m.name}
		s.DB.QueryRow(`SELECT COALESCE(path, '') FROM item WHERE id = ?`, m.id).Scan(&sample.Path)
		issue.Samples = append(issue.Samples, sample)
	}
	return issue, rows.Err()
}

// DismissHealth leaves one finding alone from now on: for MissingEpisodes the
// key is the show's id. Undone by RestoreHealth.
func (s *Store) DismissHealth(kind, key string) error {
	_, err := s.DB.Exec(`INSERT INTO health_dismissed (kind, key) VALUES (?, ?) ON CONFLICT DO NOTHING`, kind, key)
	return err
}

// RestoreHealth brings every dismissed finding back.
func (s *Store) RestoreHealth() (int, error) {
	result, err := s.DB.Exec(`DELETE FROM health_dismissed`)
	if err != nil {
		return 0, err
	}
	n, _ := result.RowsAffected()
	return int(n), nil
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
			gaps.Samples[i].Name = fmt.Sprintf("%s (%d misfiled file%s below may be these)",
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
