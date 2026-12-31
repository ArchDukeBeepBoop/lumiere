package store

import (
	"os"
	"path/filepath"
	"slices"
	"strings"
	"testing"
	"time"
)

func TestLostPicturesAreTheOnesWhoseFilesAreGone(t *testing.T) {
	s := testStore(t)
	root := filepath.Join(t.TempDir(), "It's 50% Föld_er", "images")
	os.MkdirAll(filepath.Join(root, "metadata"), 0o755)
	at := func(rel string) string { return filepath.Join(root, rel) }
	os.WriteFile(at("metadata/there-primary.jpg"), []byte("x"), 0o600)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('there', 'Movie', '', 0), ('gone', 'Movie', '', 0), ('season', 'Season', '', 1), ('elsewhere', 'Movie', '', 0), ('set', 'BoxSet', '', 1)`)
	s.DB.Exec(`INSERT INTO person (item_id, person_id, name, type) VALUES ('gone', 'someone', 'Someone', 'Actor')`)
	for _, r := range [][3]string{
		{"there", at("metadata/there-primary.jpg"), "t1"},
		{"gone", at("metadata/gone-primary.jpg"), "t2"},
		{"someone", at("metadata/someone-primary.jpg"), "t3"},
		{"season", at("metadata/gone-primary.jpg"), "inh-t2"}, // comes back with the one it borrows
		{"nobody", at("metadata/nobody-primary.jpg"), "t4"},   // of nothing in the library
		{"elsewhere", "/Volumes/Media/Film/poster.jpg", "t5"}, // not kept here
		{"set", at("set-mosaic.jpg"), "t6"},
	} {
		if err := s.SetImage(r[0], "Primary", r[1], r[2], 0); err != nil {
			t.Fatal(err)
		}
	}
	list := func() (ids []string) {
		lost, err := s.LostPictures(root)
		if err != nil {
			t.Fatal(err)
		}
		for _, l := range lost {
			ids = append(ids, l.Folder()+"/"+l.Item+strings.Join(l.Borrowers, "+"))
		}
		slices.Sort(ids)
		return ids
	}
	if got := list(); !slices.Equal(got, []string{"metadata/goneseason", "metadata/someone", "mosaic/set"}) {
		t.Fatalf("lost: %v", got)
	}
	// The whole folder gone is every picture lost, not a question without an answer.
	os.RemoveAll(filepath.Dir(root))
	if got := list(); len(got) != 4 {
		t.Errorf("with the folder gone: %v", got)
	}
	// A drive that is not attached has lost nothing.
	s.SetImage("there", "Primary", "/Volumes/Not Attached/images/metadata/there-primary.jpg", "t1", 0)
	if lost, err := s.LostPictures("/Volumes/Not Attached/images"); err != nil || len(lost) != 0 {
		t.Errorf("on a drive that is away: %v, %v", lost, err)
	}
	// Read, but not readable, is no answer.
	os.MkdirAll(filepath.Join(root, "metadata"), 0o755)
	os.Chmod(filepath.Join(root, "metadata"), 0)
	defer os.Chmod(filepath.Join(root, "metadata"), 0o755)
	if _, err := s.LostPictures(root); err == nil && os.Getuid() != 0 {
		t.Error("a folder that could not be read was taken for an empty one")
	}
}

func TestWhatBorrowsALostPictureFollowsIt(t *testing.T) {
	s := testStore(t)
	l := LostPicture{Item: "film", Kind: "Primary", Path: "/p/film.jpg", Tag: "old", Borrowers: []string{"folder"}}
	s.SetImage("film", "Primary", l.Path, "old", 0)
	s.SetImage("folder", "Primary", l.Path, "inh-old", 0)
	tag := func(id string) (v string) {
		s.DB.QueryRow(`SELECT path || ' ' || tag FROM image WHERE item_id = ?`, id).Scan(&v)
		return v
	}
	if err := s.ReplaceLost(l, "/p/film.png", "new"); err != nil {
		t.Fatal(err)
	}
	if tag("film") != "/p/film.png new" || tag("folder") != "/p/film.png inh-new" {
		t.Errorf("%q and %q", tag("film"), tag("folder"))
	}
	// Another was chosen since: nothing may write over it.
	if s.ReplaceLost(l, "/p/x.jpg", "x"); tag("film") != "/p/film.png new" {
		t.Error("an old answer replaced a newer picture")
	}
	l.Path, l.Tag = "/p/film.png", "new"
	if still, _ := s.StillLost(l); !still {
		t.Error("it is still that one")
	}
	if err := s.DropLost(l); err != nil || tag("film") != "" || tag("folder") != "" {
		t.Errorf("%v: %q and %q", err, tag("film"), tag("folder"))
	}
}

// regression: a replaced poster never reached the apps, which are told of what changes.
func TestRegressionAReplacedPictureIsAChange(t *testing.T) {
	s := testStore(t)
	s.DB.Exec(`INSERT INTO item (id, type, name, is_folder) VALUES ('film', 'Movie', '', 0)`)
	s.SetImage("film", "Primary", "/p/a.jpg", "one", 0)
	mark, _ := s.LatestChange()
	s.SetImage("film", "Primary", "/q/a.jpg", "one", 0)
	if c, _ := s.ChangesSince(mark, 10); len(c.Changed) != 0 {
		t.Error("the same picture in another place is no change to a client")
	}
	s.SetImage("film", "Primary", "/q/a.jpg", "two", 0)
	if c, _ := s.ChangesSince(mark, 10); len(c.Changed) != 1 {
		t.Errorf("a new picture is one: %+v", c)
	}
}

func TestHandPickedPicturesAreCopiedAndTheCopiesKept(t *testing.T) {
	s := testStore(t)
	root, backups := t.TempDir(), t.TempDir()
	if err := s.CopyChosen(backups); err != nil {
		t.Fatal(err)
	}
	s.SetCacheRoot(root)
	chosen := filepath.Join(root, "images", "chosen")
	os.MkdirAll(chosen, 0o755)
	at, copied := filepath.Join(chosen, "film-primary.jpg"), filepath.Join(backups, "chosen", "film-primary.jpg")
	os.WriteFile(at, []byte("mine"), 0o600)
	s.SetImage("film", "Primary", at, "t", 0)
	s.SetImage("other", "Primary", filepath.Join(root, "images", "metadata", "other-primary.jpg"), "t", 0)
	holds := func() string { b, _ := os.ReadFile(copied); return string(b) }
	old := time.Now().Add(-2 * chosenKept)

	s.CopyChosen(backups)
	if holds() != "mine" {
		t.Fatalf("the copy holds %q", holds())
	}
	os.WriteFile(at, []byte("mine, another"), 0o600)
	s.CopyChosen(backups)
	if holds() != "mine, another" {
		t.Errorf("a new choice is copied: %q", holds())
	}
	// The picture folder is emptied: this is the day the copy is for.
	os.RemoveAll(chosen)
	os.Chtimes(copied, old, old)
	s.CopyChosen(backups)
	if holds() != "mine, another" {
		t.Error("the copy went with the original")
	}
	// No title wears it: kept as long as a backup that may, then let go.
	s.DB.Exec(`UPDATE image SET path = replace(path, 'film', 'next') WHERE item_id = 'film'`)
	s.CopyChosen(backups)
	if holds() == "" {
		t.Error("let go too soon")
	}
	os.Chtimes(copied, old, old)
	s.CopyChosen(backups)
	if holds() != "" {
		t.Error("kept for ever")
	}
}
