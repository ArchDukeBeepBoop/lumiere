package safefs

import (
	"errors"
	"image"
	"io"
	"os"
)

// mostPixels is the largest picture opened: 50 megapixels take 200 MB. A small file can claim
// a hundred times that, and opening it would end the server.
const mostPixels = 50_000_000

// ErrTooLarge is a picture of more pixels than are opened.
var ErrTooLarge = errors.New("the picture is too large to open")

// Picture reads an image file. The formats are the ones the program has registered.
func Picture(path string) (image.Image, error) {
	f, err := os.Open(path)
	if err != nil {
		return nil, err
	}
	defer f.Close()
	size, _, err := image.DecodeConfig(f)
	if err != nil {
		return nil, err
	}
	if size.Width*size.Height > mostPixels {
		return nil, ErrTooLarge
	}
	if _, err := f.Seek(0, io.SeekStart); err != nil {
		return nil, err
	}
	img, _, err := image.Decode(f)
	return img, err
}
