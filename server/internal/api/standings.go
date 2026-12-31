package api

import (
	"context"
	"errors"
	"log/slog"
	"sort"
	"time"

	"lumiere-server/internal/anilist"
	"lumiere-server/internal/background"
	"lumiere-server/internal/metadata"
	"lumiere-server/internal/store"
)

// Standings: what is trending, popular and well rated, read once a day for the
// titles in the library, so a library can be put in that order. Anime is asked
// of AniList, which keeps the past and so can say how many people took a title
// up this month and this year; everything else of TMDB. Only the ids of
// matched titles are sent, and none from a library kept off the web.
type StandingsHandler struct {
	Store    *store.Store
	DataDir  string
	Identity Identity
	Log      *slog.Logger
	facts    factsCache
}

const (
	// Renamed when what is read changes, so an update reads it again at once.
	metaStandingsRead = "standings_scored_at"
	standingsEvery    = 22 * time.Hour
)

// Keep reads the standings a few minutes after start and then daily. Sleep
// holds while anything plays.
func (h *StandingsHandler) Keep() {
	for wait := 4 * time.Minute; background.Sleep(wait); wait = 30 * time.Minute {
		raw, _ := h.Store.Meta(metaStandingsRead)
		if at, err := time.Parse(time.RFC3339, raw); err == nil && time.Since(at) < standingsEvery {
			continue
		}
		h.Read(background.Context(), anilist.NewClient(), h.tmdb(), time.Now())
	}
}

func (h *StandingsHandler) tmdb() *metadata.TMDB {
	token := metadata.ReadToken(h.DataDir)
	if token == "" {
		return nil
	}
	return metadata.NewTMDB(token)
}

// Read is one pass. Each title is saved as it is answered, so a pass cut short
// keeps what it learned and what was there before; it is only marked done when
// every site answered to the end.
func (h *StandingsHandler) Read(ctx context.Context, a *anilist.Client, t *metadata.TMDB, now time.Time) {
	targets, err := h.Store.StandingTargets(now.Add(-standingsEvery + 2*time.Hour))
	if err != nil {
		h.Log.Error("standings: could not list titles", "error", err)
		return
	}
	done := h.readAniList(ctx, a, targets, now)
	if t != nil {
		done = h.readTMDB(ctx, t, targets, now) && done
		done = h.rateEpisodes(ctx, t, now) && done
	}
	if err := h.Store.SettleRatings(); err != nil {
		h.Log.Error("standings: ratings not settled", "error", err)
		return
	}
	h.facts.forget()
	if done {
		h.Store.SetMeta(metaStandingsRead, now.UTC().Format(time.RFC3339))
		h.Log.Info("standings: read", "titles", len(targets))
	}
}

func (h *StandingsHandler) readAniList(ctx context.Context, c *anilist.Client, targets []store.StandingTarget, now time.Time) bool {
	seen := map[int]bool{}
	var ids []int
	for _, t := range targets {
		for _, id := range t.AniList {
			if !seen[id] {
				seen[id] = true
				ids = append(ids, id)
			}
		}
	}
	sort.Ints(ids)
	entries := map[int]anilist.Entry{}
	days := [3]map[int]anilist.Trend{{}, {}, {}} // yesterday, a month ago, a year ago
	ago := [3]int{1, 30, 365}
	for start := 0; start < len(ids); start += 50 {
		if !background.WaitWhileWatching() {
			return false
		}
		batch := ids[start:min(start+50, len(ids))]
		got, err := c.Popularity(ctx, batch)
		if err != nil {
			h.Log.Info("standings: AniList stopped answering", "reason", err)
			return false
		}
		for _, e := range got {
			entries[e.ID] = e
		}
		for i, back := range ago {
			trends, err := c.Trends(ctx, batch, now.AddDate(0, 0, -back))
			if err != nil {
				h.Log.Info("standings: AniList stopped answering", "reason", err)
				return false
			}
			for id, v := range trends {
				days[i][id] = v
			}
		}
	}
	for _, t := range targets {
		if len(t.AniList) == 0 {
			continue
		}
		own, ok := entries[t.AniList[0]]
		if !ok {
			continue
		}
		s := store.Standing{Item: t.Item, Source: "anilist", Overall: float64(own.Popularity),
			Status: own.Status, Language: languageOfCountry[own.Country], Format: own.Format, Rating: float64(own.Score) / 10}
		for _, id := range t.AniList {
			e := entries[id]
			s.Trending = max(s.Trending, float64(days[0][id].Trending))
			month, year := gained(e, days[1], days[2], now)
			s.Month, s.Year = max(s.Month, month), max(s.Year, year)
			if e.Status == "RELEASING" {
				s.Status = e.Status // a season on now means the show is
			}
		}
		if err := h.Store.SaveStanding(s, now); err != nil {
			h.Log.Error("standings: not saved", "error", err)
			return false
		}
	}
	return true
}

// gained is how many people added an entry in the last month and year. AniList
// has gaps in its past: a day with no figure means everyone is new only for a
// title that had not aired by then. Otherwise one stands in for the other, and
// with neither it is 0, unknown, which is not ranked.
func gained(e anilist.Entry, monthAgo, yearAgo map[int]anilist.Trend, now time.Time) (month, year float64) {
	since := func(then map[int]anilist.Trend, days int) (float64, bool) {
		if was, ok := then[e.ID]; ok {
			return max(0, float64(e.Popularity-was.Popularity)), true
		}
		isNew := e.Status == "NOT_YET_RELEASED" || e.Started.After(now.AddDate(0, 0, -days))
		return float64(e.Popularity), isNew
	}
	month, knowsMonth := since(monthAgo, 30)
	year, knowsYear := since(yearAgo, 365)
	switch {
	case !knowsMonth && !knowsYear:
		return 0, 0
	case !knowsMonth:
		month = year / 12
	case !knowsYear:
		year = min(month*12, float64(e.Popularity))
	}
	return month, year
}

var languageOfCountry = map[string]string{"JP": "ja", "CN": "zh", "TW": "zh", "HK": "zh", "KR": "ko"}

func (h *StandingsHandler) readTMDB(ctx context.Context, c *metadata.TMDB, targets []store.StandingTarget, now time.Time) bool {
	for _, t := range targets {
		if len(t.AniList) > 0 || t.Tmdb == "" {
			continue
		}
		if !background.WaitWhileWatching() || ctx.Err() != nil {
			return false
		}
		got, err := c.Standing(ctx, t.Type == "Series", t.Tmdb)
		if errors.Is(err, metadata.ErrNotFound) {
			continue
		}
		if err != nil {
			h.Log.Info("standings: TMDB stopped answering", "reason", err)
			return false
		}
		rating := got.Rating
		if got.Votes == 0 {
			rating = 0
		}
		if err := h.Store.SaveStanding(store.Standing{Item: t.Item, Source: "tmdb", Trending: got.Popularity,
			Overall: float64(got.Votes), Status: got.Status, Language: got.Language, Rating: rating}, now); err != nil {
			h.Log.Error("standings: not saved", "error", err)
			return false
		}
		time.Sleep(betweenRequests)
	}
	return true
}

func (h *StandingsHandler) rateEpisodes(ctx context.Context, c *metadata.TMDB, now time.Time) bool {
	e := &metadata.Enricher{Store: h.Store, TMDB: c, Log: h.Log}
	batches, err := e.PendingEpisodeRatings(now)
	if err != nil {
		h.Log.Error("standings: could not list unrated episodes", "error", err)
		return false
	}
	for _, batch := range batches {
		if !background.WaitWhileWatching() || ctx.Err() != nil {
			return false
		}
		if err := e.RateEpisodes(ctx, batch, now); err != nil {
			h.Log.Info("standings: episode ratings stopped", "reason", err)
			return false
		}
		time.Sleep(betweenRequests)
	}
	return true
}
