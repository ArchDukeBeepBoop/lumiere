package leaks

import (
	"bytes"
	"io"
	"log/slog"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"
	"unicode/utf16"

	"lumiere-server/internal/store"
)

func held(f *Finder, text string) int { return f.In([]byte(text)) }

func TestANameIsFoundHoweverItIsWritten(t *testing.T) {
	f := NewFinder([]string{"The Quiet Orchard", "Élan Vital Études", "おねがいしずく", "Marlowe Vantongeren"}, []string{"Attic"})
	if f.Count != 5 {
		t.Fatalf("%d names, want 5", f.Count)
	}
	for text, want := range map[string]int{
		"path=/x/The.Quiet_Orchard-S01E02.mkv":  1,
		"file:///x/the%20quiet%20orchard/":      1,
		`msg="élan vital: études"`:              1,
		"作品 おねがいしずく 01":                         1,
		"credited Marlowe  Vantongeren (actor)": 1,
		"library=Attic":                         1,
		"the quiet orchards":                    0, // a longer word is another word
		`room="the quiet" orchard=3`:            0, // one value's end and the next one's name
		"the quiet, and later on an orchard":    0,
	} {
		if got := held(f, text); got != want {
			t.Errorf("%q: %d names, want %d", text, got, want)
		}
	}
}

// Every false alarm would be read, so ordinary words are never a name.
func TestOrdinaryWordsAreNotAName(t *testing.T) {
	f := NewFinder([]string{"Episode 12", "Season 2 Extras", "Neighbours", "New Folder", "42", "Up", "The Movie", "Screenings"}, []string{"TV"})
	if f.Count != 0 {
		t.Errorf("%d of them would be looked for", f.Count)
	}
	f = NewFinder([]string{"Harbour Lights", "Winter Garden Party"}, nil)
	f.Forget("Harbour Lights: The Return - 03")
	if f.Count != 1 || held(f, "Harbour Lights") != 0 || held(f, "Winter Garden Party") != 1 {
		t.Error("a name the main room has too is not the room's alone")
	}
}

// plist is a list of strings as macOS keeps settings: each follows its length with no gap, and
// one with an accent has two bytes a letter.
func plist(values ...string) []byte {
	b := []byte("bplist00")
	var places []byte
	for _, v := range values {
		places = append(places, byte(len(b)))
		units := utf16.Encode([]rune(v))
		if len(units) == len(v) {
			b = append(append(b, 0x5F, 0x10, byte(len(v))), v...)
			continue
		}
		b = append(b, 0x6F, 0x10, byte(len(units)))
		for _, u := range units {
			b = append(b, byte(u>>8), byte(u))
		}
	}
	end := make([]byte, 32)
	end[6], end[15], end[31] = 1, byte(len(places)), byte(len(b))
	return append(append(b, places...), end...)
}

// regression: read as plain text, a setting's first word had its length stuck to it, and one
// with an accent was not text at all. A list inside a list is looked through too.
func TestRegressionSettingsAreReadAsMacOSKeepsThem(t *testing.T) {
	name := "Orchardkeeping at the harbour of long titles" // 44 letters: its length reads as ","
	outer := plist("x")
	inner := plist(name, "作品のしずく")
	f := NewFinder([]string{name, "作品のしずく"}, nil)
	outer = append(append(append([]byte("bplist00"), 0x4F, 0x11, 0, byte(len(inner))), inner...), outer[len(outer)-33:]...)
	outer[len(outer)-33], outer[len(outer)-1] = 8, byte(len(outer)-33)
	n := 0
	for _, text := range texts(outer) {
		n += held(f, string(text))
	}
	if n != 2 {
		t.Errorf("found %d of 2 names in a list inside a list", n)
	}
	// Cut short or broken anywhere, it is read as it is, never past its end.
	for i := range outer {
		texts(outer[:i])
		broken := bytes.Clone(outer)
		broken[i] = 0xFF
		texts(broken)
	}
}

func TestALogIsWrittenOverAndNothingElseIs(t *testing.T) {
	dir := t.TempDir()
	log, settings := filepath.Join(dir, "a.log"), filepath.Join(dir, "a.plist")
	before := "one line\nopened The.Quiet.Orchard at 10\nplayed ÉLAN VITAL études\nask q=the%20quiet%20orchard&b=1\nlast\n"
	os.WriteFile(log, []byte(before), 0o600)
	kept := plist("the quiet orchard", "Élan vital études")
	os.WriteFile(settings, kept, 0o600)

	f := NewFinder([]string{"The Quiet Orchard", "Élan Vital Études"}, nil)
	found, unread := Look([]Place{
		{Name: "the log", Files: []string{log}, Ours: true},
		{Name: "the settings", Files: []string{settings}},
	}, f)
	if unread != 0 || len(found) != 2 || found[0] != (Found{"the log", 2, true}) || found[1] != (Found{"the settings", 2, false}) {
		t.Fatalf("found %v, unread %d", found, unread)
	}
	after, _ := os.ReadFile(log)
	if len(after) != len(before) || strings.Count(string(after), "\n") != 5 || held(f, string(after)) != 0 {
		t.Errorf("the log is now %q", after)
	}
	for _, kept := range []string{"one line\nopened ", " at 10\nplayed ", "\nask q=" + strings.Repeat("*", 21) + "&b=1\nlast\n"} {
		if !strings.Contains(string(after), kept) {
			t.Errorf("%q is gone from the log", kept)
		}
	}
	if raw, _ := os.ReadFile(settings); !bytes.Equal(raw, kept) {
		t.Error("the settings were written to")
	}
}

// "Could not be read" must not come out as "nothing there".
func TestAFileThatCannotBeReadIsCounted(t *testing.T) {
	path := filepath.Join(t.TempDir(), "locked.log")
	os.WriteFile(path, []byte("The Quiet Orchard"), 0o000)
	found, unread := Look([]Place{{Name: "x", Files: []string{path}, Ours: true}}, NewFinder([]string{"The Quiet Orchard"}, nil))
	if len(found) != 0 || unread != 1 {
		t.Errorf("found %v, unread %d", found, unread)
	}
}

// regression: a test server started on a copy of the library cleared the real one's picture
// folder (2026-12-27). One whose data is elsewhere looks at nothing but its own log.
func TestRegressionACopyOfTheServerLeavesTheRealFilesAlone(t *testing.T) {
	home := "/Users/someone"
	if got := Places(home, "/tmp/copy"); len(got) != 1 || got[0].Files[0] != "/tmp/copy/logs/*" {
		t.Errorf("a copy looks at %v", got)
	}
	if got := Places(home, home+"/Library/Application Support/LumiereServer"); len(got) < 5 {
		t.Errorf("the real one looks at %d places only", len(got))
	}
}

func library(t *testing.T) *store.Store {
	t.Helper()
	s, err := store.Open(t.TempDir())
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { s.Close() })
	for _, q := range []string{
		`INSERT INTO item (id, type, name, is_folder) VALUES ('vOpen', 'CollectionFolder', 'Films', 1), ('vRoom', 'CollectionFolder', 'Attic', 1)`,
		`INSERT INTO library_folder (view_id, folder_id) VALUES ('vOpen', 'fOpen'), ('vRoom', 'fRoom')`,
		`INSERT INTO item (id, type, name, is_folder, library_id, path) VALUES
			('open', 'Movie', 'Harbour Lights Return', 0, 'fOpen', '/m/Harbour Lights Return.mkv'),
			('room', 'Movie', 'The Quiet Orchard', 0, 'fRoom', '/r/tqo-final-cut-remux.mkv')`,
		`INSERT INTO person (item_id, person_id, name, type) VALUES
			('open', 'p1', 'Imogen Castellane', 'Actor'), ('room', 'p1', 'Imogen Castellane', 'Actor'),
			('room', 'p2', 'Marlowe Vantongeren', 'Actor')`,
	} {
		if _, err := s.DB.Exec(q); err != nil {
			t.Fatal(err)
		}
	}
	if err := s.SetMeta(store.MetaPrivateLibraries, "vRoom"); err != nil {
		t.Fatal(err)
	}
	return s
}

func told(t *testing.T, s *store.Store) *store.HealthIssue {
	t.Helper()
	issues, err := s.Health()
	if err != nil {
		t.Fatal(err)
	}
	for _, i := range issues {
		if i.Kind == "PrivateNames" {
			return &i
		}
	}
	return nil
}

func TestANightsFindingIsToldForAWeek(t *testing.T) {
	s := library(t)
	path := filepath.Join(t.TempDir(), "a.log")
	line := "tqo final cut remux by Marlowe Vantongeren in Attic, and Imogen Castellane in Harbour Lights Return\n"
	os.WriteFile(path, []byte("the quiet orchard "+line), 0o600)
	places := []Place{{Name: "the log", Files: []string{path}, Ours: true}}
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	night := time.Date(2026, 12, 28, 4, 0, 0, 0, time.Local)

	if err := Tonight(s, places, night, log); err != nil {
		t.Fatal(err)
	}
	issue := told(t, s)
	if issue == nil || issue.Count != 1 || len(issue.Samples) != 1 ||
		issue.Samples[0].Name != "4 names in the log, 28 December, now written over" {
		t.Fatalf("told %+v, want the title, its file, the person and the library", issue)
	}
	if raw, _ := os.ReadFile(path); !strings.Contains(string(raw), "Imogen Castellane in Harbour Lights Return") {
		t.Error("a name of the main room was written over")
	}
	// Clean from then on, and still told for a week: nobody may have looked that day.
	for days, want := range map[int]bool{1: true, 6: true} {
		if err := Tonight(s, places, night.AddDate(0, 0, days), log); err != nil {
			t.Fatal(err)
		}
		if (told(t, s) != nil) != want {
			t.Errorf("after %d days, told: %v", days, !want)
		}
	}
	if err := Tonight(s, places, night.AddDate(0, 0, 8), log); err != nil {
		t.Fatal(err)
	}
	if told(t, s) != nil {
		t.Error("still told after a week")
	}
}

// One that cannot be written over is found every night, and is one finding.
func TestTheSameFindingIsNotToldTwice(t *testing.T) {
	s := library(t)
	path := filepath.Join(t.TempDir(), "report")
	os.WriteFile(path, []byte("the quiet orchard"), 0o600)
	places := []Place{{Name: "macOS's reports", Files: []string{path}}}
	log := slog.New(slog.NewTextHandler(io.Discard, nil))
	for days := range 3 {
		if err := Tonight(s, places, time.Date(2026, 12, 28+days, 4, 0, 0, 0, time.Local), log); err != nil {
			t.Fatal(err)
		}
	}
	if issue := told(t, s); issue == nil || issue.Count != 1 || issue.Samples[0].Name != "1 name in macOS's reports, 30 December" {
		t.Errorf("told %+v", issue)
	}
}

// Nothing private is nothing to look for, and no row that says there might be.
func TestALibraryWithoutAPrivateRoomIsNotLookedThrough(t *testing.T) {
	s := library(t)
	s.SetMeta(store.MetaPrivateLibraries, "")
	path := filepath.Join(t.TempDir(), "a.log")
	os.WriteFile(path, []byte("the quiet orchard"), 0o600)
	if err := Tonight(s, []Place{{Name: "the log", Files: []string{path}, Ours: true}}, time.Now(), slog.New(slog.NewTextHandler(io.Discard, nil))); err != nil {
		t.Fatal(err)
	}
	if raw, _ := os.ReadFile(path); string(raw) != "the quiet orchard" || told(t, s) != nil {
		t.Error("looked for names that are not private")
	}
}
