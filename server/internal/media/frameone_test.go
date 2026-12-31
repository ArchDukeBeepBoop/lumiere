package media

import (
	"os"
	"path/filepath"
	"testing"
)

// "Use Frame from File" once read the scrubbing previews. With those gone it
// asks for one frame, and that must replace the picture the item had — a
// provider still, another episode's — and change its tag so clients refetch.
func TestAFrameOnRequestReplacesThePictureTheItemHad(t *testing.T) {
	db := artDB(t)
	db.Exec(`CREATE TABLE item_value (item_id TEXT, kind TEXT, value TEXT, PRIMARY KEY (item_id, kind, value))`)
	dir := t.TempDir()
	video := filepath.Join(dir, "a.mkv")
	os.WriteFile(video, make([]byte, 100), 0o644)
	db.Exec(`INSERT INTO item (id, type, name, path, is_folder) VALUES ('a', 'Episode', 'A', ?, 0)`, video)
	db.Exec(`INSERT INTO image (item_id, kind, idx, path, tag) VALUES ('a', 'Primary', 0, '/provider/still.jpg', 'old')`)

	real := extractFrame
	defer func() { extractFrame = real }()
	extractFrame = func(_, _ string, _ float64, out string) error {
		os.MkdirAll(filepath.Dir(out), 0o755)
		return os.WriteFile(out, []byte("jpeg"), 0o644)
	}

	if err := FrameFor(db, "ffmpeg", dir, "a"); err != nil {
		t.Fatal(err)
	}
	var path, tag string
	db.QueryRow(`SELECT path, tag FROM image WHERE item_id = 'a' AND kind = 'Primary'`).Scan(&path, &tag)
	if path != filepath.Join(dir, "chosen", "a-primary.jpg") || tag == "old" || tag == "" {
		t.Errorf("the picture was not replaced: path %q tag %q", path, tag)
	}

	// Nothing to take a frame of: said, not silently "done".
	if err := FrameFor(db, "ffmpeg", dir, "missing"); err != ErrNoFrame {
		t.Errorf("an unknown item: %v, want ErrNoFrame", err)
	}
	if err := FrameFor(db, "", dir, "a"); err != ErrNoFrame {
		t.Errorf("no ffmpeg: %v, want ErrNoFrame", err)
	}
}
