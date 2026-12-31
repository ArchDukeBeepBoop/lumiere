package safefs

import (
	"bytes"
	"encoding/binary"
	"hash/crc32"
	"image"
	"image/png"
	"os"
	"path/filepath"
	"testing"
)

// regression: a picture was opened whatever size it claimed, and one of a few hundred bytes
// could ask for all the memory there is.
func TestRegressionAPictureThatClaimsTooMuchIsNotOpened(t *testing.T) {
	var made bytes.Buffer
	if err := png.Encode(&made, image.NewRGBA(image.Rect(0, 0, 3, 2))); err != nil {
		t.Fatal(err)
	}
	at := filepath.Join(t.TempDir(), "p.png")
	os.WriteFile(at, made.Bytes(), 0o600)
	if img, err := Picture(at); err != nil || img.Bounds().Dx() != 3 {
		t.Fatalf("an ordinary one: %v", err)
	}
	// The size is in the first part, which carries its own checksum.
	huge := made.Bytes()
	binary.BigEndian.PutUint32(huge[16:], 60_000)
	binary.BigEndian.PutUint32(huge[20:], 60_000)
	binary.BigEndian.PutUint32(huge[29:], crc32.ChecksumIEEE(huge[12:29]))
	os.WriteFile(at, huge, 0o600)
	if _, err := Picture(at); err != ErrTooLarge {
		t.Errorf("one that says 60,000 by 60,000: %v", err)
	}
}
