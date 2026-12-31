package api

import (
	"context"
	"errors"
	"io"
	"net/http"
	"time"

	"lumiere-server/internal/metadata"
)

// mostPicture is the largest picture taken in. A larger one is refused: cut off there, it was
// kept as a picture that ends half way down.
const mostPicture = 32 << 20

var errTooLarge = errors.New("that picture is too large")

// readWhole reads all there is, or fails: never the first part of something longer.
func readWhole(r io.Reader, most int64) ([]byte, error) {
	body, err := io.ReadAll(io.LimitReader(r, most+1))
	if err == nil && int64(len(body)) > most {
		return nil, errTooLarge
	}
	return body, err
}

// fetchPicture downloads a picture that a request named. Only from the hosts this server
// fetches from, at every redirect too: the first hop is where a list is kept, the second is
// where it is escaped.
func fetchPicture(ctx context.Context, raw string) (metadata.Picture, error) {
	u, err := allowedArtworkURL(raw)
	if err != nil {
		return metadata.Picture{}, err
	}
	ctx, cancel := context.WithTimeout(ctx, time.Minute)
	defer cancel()
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, u.String(), nil)
	if err != nil {
		return metadata.Picture{}, err
	}
	response, err := pictureClient.Do(request)
	if err != nil {
		return metadata.Picture{}, err
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK {
		return metadata.Picture{}, errPosterUnavailable
	}
	body, err := readWhole(response.Body, mostPicture)
	if err != nil {
		return metadata.Picture{}, err
	}
	return metadata.PictureOf(body)
}

var pictureClient = &http.Client{CheckRedirect: sameHosts}

func sameHosts(r *http.Request, via []*http.Request) error {
	if len(via) >= 5 {
		return errPosterUnavailable
	}
	_, err := allowedArtworkURL(r.URL.String())
	return err
}
