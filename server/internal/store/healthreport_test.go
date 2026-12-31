package store

import (
	"fmt"
	"slices"
	"testing"
)

// oneKind is one kind's findings, all of them.
func oneKind(s *Store, kind string) (HealthIssue, error) {
	issues, err := s.HealthFor(HealthAsk{Kind: kind})
	if err != nil || len(issues) == 0 {
		return HealthIssue{}, err
	}
	return issues[0], nil
}

// healthRooms is a library of films and a private one, each with files that have no picture,
// and folders whose ids are not their libraries'.
func healthRooms(t *testing.T) *Store {
	s := testStore(t)
	must(t, s, `INSERT INTO library_folder (view_id, folder_id) VALUES ('v-films', 'f-films'), ('v-room', 'f-room')`)
	for i := range 20 {
		must(t, s, fmt.Sprintf(`INSERT INTO item (id, type, name, is_folder, path, runtime_ticks, library_id)
			VALUES ('film%d', 'Movie', 'Film %d', 0, '/m/%d.mkv', 9, 'f-films')`, i, i, i))
	}
	must(t, s, `INSERT INTO item (id, type, name, is_folder, path, runtime_ticks, library_id)
		VALUES ('quiet', 'Video', 'Quiet', 0, '/p/q.mkv', 9, 'f-room'), ('stray', 'Video', 'Stray', 0, '/x/s.mkv', 9, 'f-gone')`)
	if err := s.SetMeta(MetaPrivateLibraries, "v-room"); err != nil {
		t.Fatal(err)
	}
	return s
}

func ask(t *testing.T, s *Store, kind string, room *bool) HealthIssue {
	t.Helper()
	issues, err := s.HealthFor(HealthAsk{Kind: kind, Room: room})
	if err != nil {
		t.Fatal(err)
	}
	for _, i := range issues {
		if i.Kind == kind || kind == "" && i.Kind == "MissingArtwork" {
			return i
		}
	}
	t.Fatalf("no %s in %+v", kind, issues)
	return HealthIssue{}
}

var mainRoom, privateRoom = new(bool), func() *bool { yes := true; return &yes }()

// regression: the main room's page said 22 were wrong and could name 20: the other two were the
// private room's, which it neither explained nor could show (2026-12-28).
func TestRegressionEachRoomIsToldItsOwnHealth(t *testing.T) {
	s := healthRooms(t)
	main := ask(t, s, "", mainRoom)
	if main.Count != 22 || main.Here == nil || *main.Here != 20 || len(main.Samples) != healthSamples {
		t.Errorf("the main room: %d in all, %v here, %d shown", main.Count, main.Here, len(main.Samples))
	}
	all := ask(t, s, "MissingArtwork", mainRoom)
	if len(all.Samples) != 20 || slices.ContainsFunc(all.Samples, func(f HealthSample) bool { return f.ID == "quiet" || f.ID == "stray" }) {
		t.Errorf("the main room's own, all of them: %d", len(all.Samples))
	}
	// A folder no library owns is the private room's: nothing says it may be named outside.
	if room := ask(t, s, "MissingArtwork", privateRoom); *room.Here != 2 || len(room.Samples) != 2 {
		t.Errorf("the private room: %+v", room)
	}
	if both := ask(t, s, "", nil); both.Here != nil || both.Count != 22 {
		t.Errorf("asked for no room: %+v", both)
	}
	if err := s.SetMeta(metaDriftWarning, "watched episodes fell"); err != nil {
		t.Fatal(err)
	}
	for _, room := range []*bool{mainRoom, privateRoom} {
		if i := ask(t, s, "LibraryShrank", room); *i.Here != 1 || len(i.Samples) != 1 {
			t.Errorf("what is about the whole library is told in each room: %+v", i)
		}
	}
}

func TestAnyFindingCanBeIgnoredAndBroughtBackAlone(t *testing.T) {
	s := healthRooms(t)
	if err := s.DismissHealth("MissingArtwork", "film1", "film2", "quiet"); err != nil {
		t.Fatal(err)
	}
	if i := ask(t, s, "MissingArtwork", mainRoom); *i.Here != 18 || i.Count != 19 {
		t.Errorf("three ignored: %d here, %d in all", *i.Here, i.Count)
	}
	names := func(room *bool) (out []string) {
		found, err := s.IgnoredHealth(room)
		if err != nil {
			t.Fatal(err)
		}
		for _, f := range found {
			out = append(out, f.Kind+" "+f.Name)
		}
		return out
	}
	if got := names(mainRoom); !slices.Equal(got, []string{"MissingArtwork Film 1", "MissingArtwork Film 2"}) {
		t.Errorf("the main room's list: %v", got)
	}
	if got := names(privateRoom); !slices.Equal(got, []string{"MissingArtwork Quiet"}) {
		t.Errorf("the private room's list: %v", got)
	}
	if n, err := s.RestoreHealth("MissingArtwork", "film1"); n != 1 || err != nil {
		t.Errorf("one brought back: %d, %v", n, err)
	}
	if got := names(mainRoom); !slices.Equal(got, []string{"MissingArtwork Film 2"}) {
		t.Errorf("the others stay ignored: %v", got)
	}
	// A whole kind, and back.
	if err := s.DismissHealth("MissingArtwork", KindOff); err != nil {
		t.Fatal(err)
	}
	if i := ask(t, s, "MissingArtwork", mainRoom); !i.Off || i.Count != 0 || len(i.Samples) != 0 {
		t.Errorf("no longer looked for: %+v", i)
	}
	if got := names(privateRoom); len(got) != 2 {
		t.Errorf("a kind left out is told in both rooms: %v", got)
	}
	if n, err := s.RestoreHealth(""); n != 3 || err != nil {
		t.Errorf("everything back: %d, %v", n, err)
	}
	if i := ask(t, s, "MissingArtwork", mainRoom); i.Off || *i.Here != 20 {
		t.Errorf("after that: %+v", i)
	}
}

func TestVideosThatAreNotAllThereAreAFinding(t *testing.T) {
	s := healthRooms(t)
	must(t, s, `UPDATE item SET missing = 'holes' WHERE id = 'film3'`, `UPDATE item SET missing = 'cut' WHERE id = 'film4'`,
		`UPDATE item SET missing = 'empty', runtime_ticks = 0 WHERE id = 'film5'`)
	i := ask(t, s, "Incomplete", mainRoom)
	if len(i.Samples) != 2 || i.Samples[0].Why == "" || i.Samples[0].Path == "" {
		t.Errorf("got %+v", i)
	}
	// An empty one plays nothing: told once, as that.
	if u := ask(t, s, "Unreadable", mainRoom); len(u.Samples) != 1 || u.Samples[0].Why != "empty" {
		t.Errorf("got %+v", u)
	}
}

func TestWhatIsNewIsCountedInItsRoom(t *testing.T) {
	s := healthRooms(t)
	s.SnapshotHealth()
	must(t, s, `INSERT INTO item (id, type, name, is_folder, path, runtime_ticks, library_id)
		VALUES ('new', 'Video', 'New', 0, '/p/n.mkv', 9, 'f-room')`)
	for room, want := range map[*bool]int{mainRoom: 20, privateRoom: 2, nil: 22} {
		issues, err := s.HealthFor(HealthAsk{Room: room})
		if err != nil {
			t.Fatal(err)
		}
		s.AttachSince(issues, room)
		at := slices.IndexFunc(issues, func(i HealthIssue) bool { return i.Kind == "MissingArtwork" })
		if since := issues[at].Since; since == nil || *since != want {
			t.Errorf("yesterday's count is %v, want %d", since, want)
		}
	}
	// A note from before the rooms were counted apart says nothing for one of them.
	if err := s.SetMeta(metaHealthSnapshot, `{"MissingArtwork":22}`); err != nil {
		t.Fatal(err)
	}
	issues, _ := s.HealthFor(HealthAsk{Kind: "MissingArtwork", Room: mainRoom})
	if s.AttachSince(issues, mainRoom); issues[0].Since != nil {
		t.Error("compared with both rooms' count")
	}
}
