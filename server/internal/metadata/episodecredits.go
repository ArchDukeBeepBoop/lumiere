package metadata

import (
	"context"
	"errors"
	"fmt"
	"time"

	"lumiere-server/internal/store"
)

// Episode credits: the short appearances.
//
// Credits were kept for films and shows only, so a guest star's one episode,
// or the director of one episode, reached no person page and no episode's Cast
// & Crew — and a show's page, which lists the episode on screen, never named
// that episode's director. TMDB sends every episode's guest stars and crew in
// the season answer this pass already fetches; they are kept now, on the
// episode, where the facts beside them are TMDB's account of this file.

// episodeCrewJobs are the crew credits kept for one episode: who directed and
// who wrote it. A show's producers are on the show; per episode they are noise.
var episodeCrewJobs = map[string]string{
	"Director": "Director", "Writer": "Writer", "Screenplay": "Writer",
	"Teleplay": "Writer", "Story": "Writer",
}

type tmdbEpisode struct {
	EpisodeNumber int     `json:"episode_number"`
	StillPath     string  `json:"still_path"`
	Name          string  `json:"name"`
	Overview      string  `json:"overview"`
	AirDate       string  `json:"air_date"`
	Rating        float64 `json:"vote_average"`
	GuestStars    []struct {
		ID          int    `json:"id"`
		Name        string `json:"name"`
		Character   string `json:"character"`
		Order       int    `json:"order"`
		ProfilePath string `json:"profile_path"`
	} `json:"guest_stars"`
	Crew []struct {
		ID          int    `json:"id"`
		Name        string `json:"name"`
		Job         string `json:"job"`
		ProfilePath string `json:"profile_path"`
	} `json:"crew"`
}

// Season is one season as TMDB lists it: its poster and every episode in it.
type Season struct {
	Poster   string
	Episodes map[int]EpisodeFacts
}

// Season is a season's poster, and every episode's still, title, synopsis, air
// date and credits, from the one request.
func (t *TMDB) Season(ctx context.Context, seriesID string, season int) (Season, error) {
	var payload struct {
		PosterPath string        `json:"poster_path"`
		Episodes   []tmdbEpisode `json:"episodes"`
	}
	path := fmt.Sprintf("/3/tv/%s/season/%d", seriesID, season)
	if err := t.get(ctx, path, nil, &payload); err != nil {
		return Season{}, err
	}
	facts := map[int]EpisodeFacts{}
	for _, episode := range payload.Episodes {
		facts[episode.EpisodeNumber] = EpisodeFacts{
			StillPath: episode.StillPath, Name: episode.Name,
			Overview: episode.Overview, AirDate: episode.AirDate, Rating: episode.Rating,
			Credits: episode.credits(),
		}
	}
	return Season{Poster: payload.PosterPath, Episodes: facts}, nil
}

// SeasonEpisodes is every episode TMDB lists for one season.
func (t *TMDB) SeasonEpisodes(ctx context.Context, seriesID string, season int) (map[int]EpisodeFacts, error) {
	listing, err := t.Season(ctx, seriesID, season)
	return listing.Episodes, err
}

// credits are the guest stars in billing order, then the director and writers.
func (ep tmdbEpisode) credits() []Credit {
	var out []Credit
	for _, g := range ep.GuestStars {
		out = append(out, Credit{TmdbID: g.ID, Name: g.Name, Role: g.Character,
			Type: "GuestStar", Order: g.Order, ProfilePath: g.ProfilePath})
	}
	seen := map[string]bool{}
	for _, c := range ep.Crew {
		kind, wanted := episodeCrewJobs[c.Job]
		key := fmt.Sprint(c.ID, "/", kind)
		if !wanted || seen[key] {
			continue
		}
		seen[key] = true
		out = append(out, Credit{TmdbID: c.ID, Name: c.Name, Role: c.Job,
			Type: kind, Order: maxCast + len(out), ProfilePath: c.ProfilePath})
	}
	return out
}

// fileEpisodeCredits keeps an episode's credits when its TMDB entry is this
// episode (keep), and records either way that they were asked for. A file that
// TMDB numbers differently would otherwise take another episode's guest stars.
//
// No portraits are fetched here: a season is a dozen guest stars an episode,
// and a face already on file from a film or a show is shown anyway.
func (e *Enricher) fileEpisodeCredits(itemID string, credits []Credit, keep bool) error {
	if keep {
		for _, c := range credits {
			personID, err := e.personID(c)
			if err != nil {
				return err
			}
			if _, err := e.Store.DB.Exec(`
				INSERT INTO person (item_id, person_id, name, role, type, sort_order)
				VALUES (?,?,?,?,?,?)
				ON CONFLICT(item_id, person_id, type, role) DO NOTHING`,
				itemID, personID, c.Name, c.Role, c.Type, c.Order); err != nil {
				return err
			}
		}
	}
	_, err := e.Store.DB.Exec(`
		INSERT INTO item_value (item_id, kind, value) VALUES (?, 'credits:asked', ?)
		ON CONFLICT DO NOTHING`, itemID, time.Now().UTC().Format(time.RFC3339))
	return err
}

// isSameEpisode is nameEpisode's judgement without its writes: false when the
// file's own title says TMDB's entry for this number is another episode.
func (e *Enricher) isSameEpisode(itemID string, f EpisodeFacts) bool {
	own, others := e.fileTitles(itemID)
	return store.JudgeProviderTitle(f.Name, own, others) != store.TitleShifted
}

// PendingEpisodeCredits lists episodes the pass looked up before credits were
// kept — answered for their still and title, never for their credits — one
// batch per season, so each season costs one request.
func (e *Enricher) PendingEpisodeCredits(limit int) ([]SeasonBatch, error) {
	rows, err := e.Store.DB.Query(`
		SELECT parent.name,
		       COALESCE(own.value, v.value),
		       COALESCE(own_n.value, ep.parent_index_number),
		       ep.index_number, ep.id, COALESCE(g.value, '')
		-- The ones asked are taken away first, as two sorted lists. Checked one
		-- episode at a time, an empty backlog read all 40,000: 2.4 seconds,
		-- asked every five minutes.
		FROM (SELECT item_id FROM item_value WHERE kind = 'episode:enriched'
		      EXCEPT SELECT item_id FROM item_value WHERE kind = 'credits:asked') done
		CROSS JOIN item ep ON ep.id = done.item_id AND ep.type = 'Episode'
		JOIN item parent ON parent.id = ep.series_id AND parent.type = 'Series'
		LEFT JOIN item_value v ON v.item_id = parent.id AND v.kind = 'provider:Tmdb'
		LEFT JOIN item_value g ON g.item_id = parent.id AND g.kind = '`+episodeGroupKind+`'
		LEFT JOIN item_value own ON own.item_id = ep.parent_id AND own.kind = 'provider:Tmdb'
		LEFT JOIN item_value own_n ON own_n.item_id = ep.parent_id AND own_n.kind = 'provider:TmdbSeason'
		WHERE ep.extra_type IS NULL AND `+store.LookupAllowed("ep")+`
		  AND COALESCE(own.value, v.value) IS NOT NULL
		  AND COALESCE(own_n.value, ep.parent_index_number) IS NOT NULL
		  AND ep.index_number IS NOT NULL
		-- No ORDER BY: which season goes first does not matter.
		LIMIT ?`, limit)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	return scanBatches(rows)
}

// EnrichEpisodeCredits asks one season for its credits only, and files them on
// the episodes they belong to. Returns how many episodes were credited.
func (e *Enricher) EnrichEpisodeCredits(ctx context.Context, batch SeasonBatch) (int, error) {
	facts, err := e.seasonFacts(ctx, batch)
	if errors.Is(err, ErrNotFound) {
		facts, err = map[int]EpisodeFacts{}, nil
	}
	if err != nil {
		return 0, err
	}
	credited := 0
	for number, itemID := range batch.each() {
		f, found := facts[number]
		keep := found && len(f.Credits) > 0 && e.isSameEpisode(itemID, f)
		if err := e.fileEpisodeCredits(itemID, f.Credits, keep); err != nil {
			return credited, err
		}
		if keep {
			credited++
		}
	}
	return credited, nil
}
