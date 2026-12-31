package metadata

import (
	"context"
	"errors"

	"lumiere-server/internal/store"
)

// One title looked up again: Refresh, Replace, and Identify on a season. By the match it has,
// and by its name only where it has none: a search beside a match gave the title a second one,
// or put another show's backdrop on what had just been identified by hand.

// Over is what a look-up may write over.
type Over int

const (
	// Gaps: nothing. Refresh.
	Gaps Over = iota
	// Automatic: what an earlier look-up put there. Identify.
	Automatic
	// Everything: what was picked or typed by hand too, but never a locked field. Replace.
	Everything
)

// Refusal is why a title can't be looked up, in words for the person who asked.
type Refusal string

func (r Refusal) Error() string { return string(r) }

const (
	ErrNotLookedUp Refusal = "titles in this library are not looked up on the movie database"
	ErrNoMatch     Refusal = "the movie database has nothing by this name, but Identify can search by another"
	ErrTwoMatches  Refusal = "this title has two matches on the movie database, and Identify settles which is right"
	ErrOtherTitle  Refusal = "its match on the movie database is another title, and Identify can correct it"
	ErrNoShow      Refusal = "its show has no match on the movie database yet, and Identify can find one"
)

// LookedUp is nil for a title that may be asked about at all.
func (e *Enricher) LookedUp(id string) error {
	var allowed bool
	if err := e.Store.DB.QueryRow(`SELECT `+store.LookupAllowedClause+` FROM item WHERE id = ?`, id).Scan(&allowed); err != nil {
		return err
	}
	if !allowed {
		return ErrNotLookedUp
	}
	return nil
}

// Again looks one title up. Only what came replaces anything, and only once it has.
func (e *Enricher) Again(ctx context.Context, item Pending, over Over) error {
	if err := e.LookedUp(item.ID); err != nil {
		return err
	}
	switch item.Type {
	case "Movie", "Series":
		return e.titleAgain(ctx, item, over)
	case "Season", "Episode":
		// By the season's own match, or its show's.
		var matched bool
		if err := e.Store.DB.QueryRow(`SELECT EXISTS (SELECT 1 FROM item_value v JOIN item i ON i.id = ?
			WHERE v.kind = 'provider:Tmdb' AND v.item_id IN (i.series_id, i.parent_id, CASE i.type WHEN 'Season' THEN i.id END))`,
			item.ID).Scan(&matched); err != nil {
			return err
		}
		if !matched {
			return ErrNoShow
		}
		if item.Type == "Season" {
			return e.seasonAgain(ctx, item.ID, over)
		}
		return e.episodesAgain(ctx, ` AND ep.id = ?`, item.ID, over)
	}
	return nil
}

func (e *Enricher) titleAgain(ctx context.Context, item Pending, over Over) error {
	matches, err := e.Store.ItemValues(item.ID, "provider:Tmdb")
	if err != nil {
		return err
	}
	unmatched := len(matches) == 0
	if unmatched {
		found, err := e.Enrich(ctx, item)
		if err != nil {
			return err
		}
		if !found {
			return ErrNoMatch
		}
		if matches, err = e.Store.ItemValues(item.ID, "provider:Tmdb"); err != nil {
			return err
		}
	}
	if len(matches) != 1 {
		return ErrTwoMatches
	}
	item.TmdbID = matches[0]
	ask := e.TMDB.Movie
	if item.Type == "Series" {
		ask = e.TMDB.Series
	}
	details, err := ask(ctx, item.TmdbID)
	if errors.Is(err, ErrNotFound) || (err == nil && !matchFits(item, details)) {
		if unmatched {
			return nil // found a moment ago as the other kind, and filled in from there
		}
		return ErrOtherTitle
	}
	if err != nil {
		return err
	}
	if over == Gaps {
		err = e.apply(item, details)
	} else if err = e.Store.SetItemValue(item.ID, store.MatchRefreshKind, store.MatchAgain); err == nil {
		_, err = e.Rematch(ctx, item)
	}
	if err != nil {
		return err
	}
	return e.picturesAgain(item.ID, details, over)
}

func (e *Enricher) picturesAgain(id string, details Details, over Over) error {
	var failed error
	for _, picture := range []struct{ kind, size, path string }{
		{"Primary", "w780", details.PosterPath}, {"Backdrop", "w1280", details.BackdropPath},
	} {
		if picture.path == "" {
			continue
		}
		gives, err := e.givesWay(id, picture.kind, over)
		if err == nil && gives {
			err = e.putImage(id, picture.kind, picture.size+picture.path, over == Everything)
		}
		failed = errors.Join(failed, err)
	}
	return failed
}

// givesWay says whether the picture an item has may be replaced by TMDB's.
func (e *Enricher) givesWay(id, kind string, over Over) (bool, error) {
	source := e.Store.PictureSource(id, kind)
	switch {
	case source == "" || over == Everything:
		return true, nil
	case store.HandPicked(source):
		return false, nil
	case over == Automatic || source == store.SourceFrame:
		return true, nil
	case kind != "Primary":
		return false, nil
	}
	prefer, err := e.Store.PosterPreference()
	return source == store.SourceAniList && store.PosterWins(source, store.SourceTMDB, prefer), err
}

func (e *Enricher) seasonAgain(ctx context.Context, id string, over Over) error {
	seasons, err := e.seasons(` AND s.id = ?`, 1, id)
	if err != nil {
		return err
	}
	for _, season := range seasons {
		path, err := e.TMDB.SeasonPoster(ctx, season.TmdbID, season.Number)
		if err != nil && !errors.Is(err, ErrNotFound) {
			return err
		}
		if err := e.picturesAgain(id, Details{PosterPath: path}, over); err != nil {
			return err
		}
	}
	return e.episodesAgain(ctx, ` AND ep.season_id = ?`, id, over)
}

func (e *Enricher) episodesAgain(ctx context.Context, and, id string, over Over) error {
	batches, err := e.episodes(and, -1, id)
	if err != nil {
		return err
	}
	for _, batch := range batches {
		facts, err := e.seasonFacts(ctx, batch)
		if errors.Is(err, ErrNotFound) {
			continue
		}
		if err != nil {
			return err
		}
		for number, episode := range batch.each() {
			if f, found := facts[number]; found && over != Gaps {
				if err := e.makeRoom(episode, f); err != nil {
					return err
				}
			}
		}
		if _, err := e.fileEpisodes(batch, facts, over); err != nil {
			return err
		}
	}
	return nil
}

// makeRoom empties what an episode's facts are about to fill, and nothing they are silent on.
func (e *Enricher) makeRoom(id string, f EpisodeFacts) error {
	own, others := e.fileTitles(id)
	if store.JudgeProviderTitle(f.Name, own, others) == store.TitleShifted {
		return nil // another episode's
	}
	for _, field := range []struct {
		came          bool
		lock, setting string
	}{
		{f.Overview != "", "Overview", `overview = NULL`},
		{f.Rating > 0, "CommunityRating", `community_rating = NULL`},
		{f.AirDate != "", "PremiereDate", `premiere_date = NULL`},
	} {
		if !field.came || e.Store.IsLocked(id, field.lock) {
			continue
		}
		if _, err := e.Store.DB.Exec(`UPDATE item SET `+field.setting+` WHERE id = ?`, id); err != nil {
			return err
		}
	}
	if f.Name == "" || e.Store.IsLocked(id, "Name") {
		return nil
	}
	return e.Store.SetItemValue(id, replaceableNameKind, "1")
}
