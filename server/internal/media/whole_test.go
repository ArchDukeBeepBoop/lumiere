package media

import (
	"bytes"
	"encoding/binary"
	"os"
	"path/filepath"
	"testing"
)

// matroska is a file that says it holds body bytes, and holds what it is given.
func matroska(says int64, body []byte) []byte {
	b := []byte{0x1A, 0x45, 0xDF, 0xA3, 0x84, 1, 2, 3, 4, 0x18, 0x53, 0x80, 0x67, 0x01}
	var size [8]byte
	binary.BigEndian.PutUint64(size[:], uint64(says))
	return append(append(b, size[1:]...), body...)
}

func mp4(says uint32, body []byte) []byte {
	b := []byte{0, 0, 0, 16, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm', 0, 0, 0, 1}
	b = binary.BigEndian.AppendUint32(b, says+8)
	return append(append(b, "mdat"...), body...)
}

func TestWhatAFileIsMissing(t *testing.T) {
	const size = 4 << 20
	picture := bytes.Repeat([]byte{7, 1, 9}, size/3)
	holed := bytes.Clone(picture)
	clear(holed[2<<20 : 3<<20])
	tail := bytes.Clone(picture)
	clear(tail[len(tail)-(300<<10):])
	unknown := matroska(0, picture)
	copy(unknown[13:], []byte{0x01, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF, 0xFF})
	toTheEnd := mp4(0, picture)
	binary.BigEndian.PutUint32(toTheEnd[16:], 0)

	for name, c := range map[string]struct {
		file []byte
		want string
	}{
		"a whole Matroska":                      {matroska(int64(len(picture)), picture), ""},
		"a whole MP4":                           {mp4(uint32(len(picture)), picture), ""},
		"one that never says its size":          {unknown, ""},
		"an MP4 whose last box runs to the end": {toTheEnd, ""},
		"another kind of file":                  {append([]byte("RIFF"), picture...), ""},
		"a last block that was not written":     {matroska(int64(len(picture)+(40<<10)), picture), ""},
		"nothing at all":                        {nil, MissingAll},
		"only zeros":                            {make([]byte, size), MissingAll},
		"a hole in the middle":                  {matroska(int64(len(holed)), holed), MissingParts},
		"a hole at the end":                     {mp4(uint32(len(tail)), tail), MissingParts},
		"a Matroska cut short":                  {matroska(size*3, picture), MissingEnd},
		"an MP4 cut short":                      {mp4(size*3, picture), MissingEnd},
	} {
		path := filepath.Join(t.TempDir(), "film")
		if err := os.WriteFile(path, c.file, 0o600); err != nil {
			t.Fatal(err)
		}
		if got, err := Missing(path); err != nil || got != c.want {
			t.Errorf("%s: %q (%v), want %q", name, got, err, c.want)
		}
	}
	if _, err := Missing(filepath.Join(t.TempDir(), "gone")); !IsGone(err) {
		t.Errorf("a file that isn't there: %v", err)
	}
}
