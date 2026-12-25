package anilist

import (
	"context"
	"time"
)

// Entry is one entry's popularity and format, for ranking.
type Entry struct {
	ID         int
	Popularity int
	Format     string
	// Status and Country as AniList spells them: RELEASING, JP. Score is out
	// of a hundred, 0 where too few have voted.
	Status, Country string
	Score           int
	// Started is the first day it aired, zero where AniList has no year.
	Started time.Time
}

// Trend is one entry's figures on one past day.
type Trend struct {
	Trending, Popularity int
}

// Popularity reads up to fifty entries' popularity — how many AniList users
// list each — and format.
func (c *Client) Popularity(ctx context.Context, ids []int) ([]Entry, error) {
	var data struct {
		Page struct {
			Media []struct {
				ID         int                            `json:"id"`
				Popularity int                            `json:"popularity"`
				Format     string                         `json:"format"`
				Status     string                         `json:"status"`
				Country    string                         `json:"countryOfOrigin"`
				Score      int                            `json:"averageScore"`
				Start      struct{ Year, Month, Day int } `json:"startDate"`
			} `json:"media"`
		} `json:"Page"`
	}
	query := "query($ids: [Int]) { Page(perPage: 50) { media(id_in: $ids, type: ANIME) { id popularity format status countryOfOrigin averageScore startDate { year month day } } } }"
	if err := c.post(ctx, query, map[string]any{"ids": ids}, &data); err != nil {
		return nil, err
	}
	out := make([]Entry, 0, len(data.Page.Media))
	for _, m := range data.Page.Media {
		var started time.Time
		if m.Start.Year > 0 {
			started = time.Date(m.Start.Year, time.Month(max(1, m.Start.Month)), max(1, m.Start.Day), 0, 0, 0, 0, time.UTC)
		}
		out = append(out, Entry{ID: m.ID, Popularity: m.Popularity, Format: m.Format,
			Status: m.Status, Country: m.Country, Score: m.Score, Started: started})
	}
	return out, nil
}

// Trends reads up to fifty entries' figures as they stood on a past day.
// AniList keeps one a day for each entry; one it has none for is left out.
func (c *Client) Trends(ctx context.Context, ids []int, day time.Time) (map[int]Trend, error) {
	var data struct {
		Page struct {
			Trends []struct {
				MediaID    int `json:"mediaId"`
				Trending   int `json:"trending"`
				Popularity int `json:"popularity"`
			} `json:"mediaTrends"`
		} `json:"Page"`
	}
	query := `query($ids: [Int], $from: Int, $to: Int) { Page(perPage: 50) {
		mediaTrends(mediaId_in: $ids, date_greater: $from, date_lesser: $to) { mediaId trending popularity } } }`
	vars := map[string]any{"ids": ids, "from": day.Add(-24 * time.Hour).Unix(), "to": day.Unix()}
	if err := c.post(ctx, query, vars, &data); err != nil {
		return nil, err
	}
	out := map[int]Trend{}
	for _, t := range data.Page.Trends {
		out[t.MediaID] = Trend{Trending: t.Trending, Popularity: t.Popularity}
	}
	return out, nil
}
