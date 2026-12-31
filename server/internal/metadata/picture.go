package metadata

import (
	"context"
	"crypto/sha256"
	"encoding/hex"
	"errors"
	"fmt"
	"io"
	"net/http"
	"strings"
)

// Picture is one picture as it was downloaded.
type Picture struct {
	Body []byte
	// Tag is its fingerprint: what the library records it under, and what clients keep
	// their copy under and never ask about again.
	Tag string
	Ext string
}

// maxPicture caps one download: the size is otherwise somebody else's to choose.
const maxPicture = 24 << 20

// ErrBusy is TMDB asking to be asked less often.
var ErrBusy = errors.New("TMDB is busy")

// Picture downloads one of TMDB's pictures by its size and path, "w780/abc.jpg".
// ErrNotFound is TMDB's word that there is none; any other error is no answer.
func (t *TMDB) Picture(ctx context.Context, path string) (Picture, error) {
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, ImageBase+path, nil)
	if err != nil {
		return Picture{}, err
	}
	response, err := t.HTTP.Do(request)
	if err != nil {
		return Picture{}, err
	}
	defer response.Body.Close()
	switch response.StatusCode {
	case http.StatusOK:
	case http.StatusNotFound:
		return Picture{}, fmt.Errorf("image: %w", ErrNotFound)
	case http.StatusTooManyRequests:
		return Picture{}, fmt.Errorf("image: %w", ErrBusy)
	default:
		return Picture{}, fmt.Errorf("image: %s", response.Status)
	}
	body, err := io.ReadAll(io.LimitReader(response.Body, maxPicture+1))
	if err != nil {
		return Picture{}, err
	}
	if len(body) > maxPicture {
		return Picture{}, errNotAPicture
	}
	return PictureOf(body)
}

var errNotAPicture = errors.New("image: what came is not a picture")

// PictureOf is a picture by what its bytes say it is, and an error for anything else: the
// sign-in page of a hotel's network arrives as readily.
func PictureOf(body []byte) (Picture, error) {
	kind := http.DetectContentType(body)
	if !strings.HasPrefix(kind, "image/") {
		return Picture{}, errNotAPicture
	}
	sum := sha256.Sum256(body)
	p := Picture{Body: body, Tag: hex.EncodeToString(sum[:16]), Ext: ".jpg"}
	switch kind {
	case "image/png":
		p.Ext = ".png"
	case "image/webp":
		p.Ext = ".webp"
	}
	return p, nil
}
