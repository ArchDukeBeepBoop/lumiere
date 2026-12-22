package anilist

import "context"

// Entry is one entry's popularity and format, for ranking.
type Entry struct {
	ID         int
	Popularity int
	Format     string
}

// Popularity reads up to fifty entries' popularity — how many AniList users
// list each — and format.
func (c *Client) Popularity(ctx context.Context, ids []int) ([]Entry, error) {
	var data struct {
		Page struct {
			Media []struct {
				ID         int    `json:"id"`
				Popularity int    `json:"popularity"`
				Format     string `json:"format"`
			} `json:"media"`
		} `json:"Page"`
	}
	query := "query($ids: [Int]) { Page(perPage: 50) { media(id_in: $ids, type: ANIME) { id popularity format } } }"
	if err := c.post(ctx, query, map[string]any{"ids": ids}, &data); err != nil {
		return nil, err
	}
	out := make([]Entry, 0, len(data.Page.Media))
	for _, m := range data.Page.Media {
		out = append(out, Entry{ID: m.ID, Popularity: m.Popularity, Format: m.Format})
	}
	return out, nil
}
