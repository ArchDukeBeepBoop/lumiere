package safefs

import (
	"os"
	"path/filepath"
	"testing"
)

func TestGoneIsNotTheSameAsOutOfReach(t *testing.T) {
	dir := t.TempDir()
	here := filepath.Join(dir, "here.jpg")
	os.WriteFile(here, []byte("x"), 0o600)
	if Gone(here) || !Gone(filepath.Join(dir, "not.jpg")) {
		t.Error("a file that is there is not gone, and one that is not is")
	}
	if Gone("/Volumes/Not Plugged In/pictures/a.jpg") {
		t.Error("a drive that is not attached says nothing about its files")
	}
	shut := filepath.Join(dir, "shut")
	os.Mkdir(shut, 0o000)
	defer os.Chmod(shut, 0o700)
	if os.Getuid() != 0 && Gone(filepath.Join(shut, "a.jpg")) {
		t.Error("a folder that cannot be looked in says nothing either")
	}
}

// regression: a write cut short left half a picture under the final name.
func TestRegressionAWriteIsWholeOrNotThere(t *testing.T) {
	dir := t.TempDir()
	at := filepath.Join(dir, "a.jpg")
	os.WriteFile(at, []byte("the old picture"), 0o600)
	held, err := os.Open(at)
	if err != nil {
		t.Fatal(err)
	}
	defer held.Close()
	if err := WriteFile(dir, at, []byte("new"), 0o644); err != nil {
		t.Fatal(err)
	}
	// Someone reading the old one goes on reading the old one: it was replaced, not written over.
	old := make([]byte, 32)
	if n, _ := held.Read(old); string(old[:n]) != "the old picture" {
		t.Errorf("the old file was written over: %q", old[:n])
	}
	if data, _ := os.ReadFile(at); string(data) != "new" {
		t.Errorf("wrote %q", data)
	}
	if info, _ := os.Stat(at); info.Mode().Perm() != 0o644 {
		t.Errorf("mode %v", info.Mode())
	}
	if left, _ := os.ReadDir(dir); len(left) != 1 {
		t.Errorf("%d files left, want one", len(left))
	}
}
