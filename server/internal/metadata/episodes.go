package metadata

import (
	"context"
	"errors"
	"path/filepath"
	"strings"
	"time"

	"lumiere-server/internal/store"
)

// SeasonBatch is one season's worth of episodes that have no picture.
//
// Grouped by season, and that is the whole reason this is not per episode:
// TMDB returns a season's episodes in one response, so a season of twenty-four
// costs one request rather than twenty-four. Asking per episode would make a
// library of 39,000 episodes a day's work and a rate limit.
type SeasonBatch struct {
	SeriesName string
	// NamedBy is an episode of the show the name is of: two shows can share a batch.
	NamedBy string
	TmdbID  string
	Season  int
	// Group is the TMDB episode group the owner chose for this show, or ""
	// for TMDB's own season order. See episodegroups.go.
	Group string
	// Episodes is episode number → every item carrying it, for the ones
	// with something missing. See each, in batch.go.
	Episodes map[int][]string
}

// PendingEpisodeArt lists seasons holding episodes with no picture.
//
// Freshly scanned shows arrive with no episode artwork at all — Jellyfin writes
// stills when it identifies the episodes, which for a show it never identified
// is never. A blank strip of episodes is the most visible gap a new show has.
func (e *Enricher) PendingEpisodeArt(limit int) ([]SeasonBatch, error) {
	return e.episodes(`
		  -- Not a loose file the repair filed under Specials: its number came
		  -- from a filename, not from the show's list of specials, and TMDB's
		  -- special of that number is almost always another thing entirely.
		  AND NOT EXISTS (SELECT 1 FROM repair_log r WHERE r.step = 'seat' AND r.item_id = ep.id
		                  AND r.created = 0 AND ep.parent_index_number = 0)
		  -- Missing a still, a title, or a synopsis.
		  AND (
			NOT EXISTS (SELECT 1 FROM image g WHERE g.item_id = ep.id AND g.kind = 'Primary')
			OR COALESCE(ep.overview, '') = ''
			OR `+filenameNameClause("ep")+`
			OR EXISTS (SELECT 1 FROM item_value r WHERE r.item_id = ep.id AND r.kind = '`+replaceableNameKind+`')
		  )
		  -- Asked and answered: an episode TMDB had nothing for is recorded
		  -- once rather than re-asked every pass.
		  AND NOT EXISTS (
			SELECT 1 FROM item_value asked
			WHERE asked.item_id = ep.id AND asked.kind IN ('provider:none', 'episode:enriched')
		  )`, limit)
}

// episodes lists the episodes TMDB can be asked about, a season at a time, newest first:
// all of them for a limit of -1.
func (e *Enricher) episodes(and string, limit int, args ...any) ([]SeasonBatch, error) {
	rows, err := e.Store.DB.Query(`
		-- The season's own match wins over the show's, for a season identified
		-- by hand as a different show. See PendingSeasons.
		SELECT parent.name,
		       COALESCE(own.value, v.value),
		       COALESCE(own_n.value, ep.parent_index_number),
		       ep.index_number, ep.id, COALESCE(g.value, '')
		FROM item ep
		JOIN item parent ON parent.id = ep.series_id AND parent.type = 'Series'
		LEFT JOIN item_value v ON v.item_id = parent.id AND v.kind = 'provider:Tmdb'
		LEFT JOIN item_value g ON g.item_id = parent.id AND g.kind = '`+episodeGroupKind+`'
		LEFT JOIN item_value own ON own.item_id = ep.parent_id AND own.kind = 'provider:Tmdb'
		LEFT JOIN item_value own_n ON own_n.item_id = ep.parent_id AND own_n.kind = 'provider:TmdbSeason'
		WHERE ep.type = 'Episode' AND ep.extra_type IS NULL AND `+store.LookupAllowed("ep")+`
		  AND COALESCE(own.value, v.value) IS NOT NULL
		  AND COALESCE(own_n.value, ep.parent_index_number) IS NOT NULL
		  AND ep.index_number IS NOT NULL`+and+`
		ORDER BY ep.date_created DESC
		LIMIT ?`, append(args, limit)...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()

	return scanBatches(rows)
}

// EpisodeFacts is what one season listing says about one episode.
type EpisodeFacts struct {
	StillPath string
	Name      string
	Overview  string
	AirDate   string
	// Rating is out of ten, 0 where nobody has voted.
	Rating float64
	// Credits are the episode's guest stars, director and writers. See
	// episodecredits.go.
	Credits []Credit
}

// EnrichEpisodes fetches one season's stills and files them.
//
// Returns how many pictures were stored. Every episode in the batch is marked
// either way — with a picture, or as asked — so a season TMDB has nothing for
// is never queued again.
func (e *Enricher) EnrichEpisodes(ctx context.Context, batch SeasonBatch) (int, error) {
	facts, err := e.seasonFacts(ctx, batch)
	if errors.Is(err, ErrNotFound) {
		return 0, e.markAllMissed(batch)
	}
	if err != nil {
		return 0, err
	}
	return e.fileEpisodes(batch, facts, Gaps)
}

// fileEpisodes writes a season's listing to its episodes. The text only fills what is empty:
// see makeRoom.
func (e *Enricher) fileEpisodes(batch SeasonBatch, facts map[int]EpisodeFacts, over Over) (int, error) {
	e.recordAired(batch, facts)

	stored, unreachable := 0, false
	for number, itemID := range batch.each() {
		f, found := facts[number]
		if !found {
			if err := e.markMissed(itemID); err != nil {
				return stored, err
			}
			continue
		}
		same, err := e.nameEpisode(itemID, f)
		if err != nil {
			return stored, err
		}
		if err := e.fileEpisodeCredits(itemID, f.Credits, same); err != nil {
			return stored, err
		}
		if same {
			if err := e.Store.FillRating(itemID, f.Rating); err != nil {
				return stored, err
			}
		}
		// A null still path joined onto the image base produces a URL that
		// 404s, so it is skipped rather than fetched and failed per episode.
		// Nor a still of a different episode. See nameEpisode.
		gives, err := e.givesWay(itemID, "Primary", over)
		if err != nil {
			return stored, err
		}
		if f.StillPath != "" && same && gives {
			if unreachable {
				continue // asked again on another pass, with the rest of the season
			}
			err := e.putImage(itemID, "Primary", "w780"+f.StillPath, over == Everything)
			if err != nil {
				e.Log.Info("metadata: episode still not fetched",
					"tmdb", batch.TmdbID, "season", batch.Season, "episode", number, "reason", err)
			} else {
				stored++
			}
			if unreachable = err != nil && !errors.Is(err, ErrNotFound); unreachable {
				continue
			}
		}
		// Answered, whatever the answer held: an episode TMDB names but has no
		// still for is still an episode TMDB has told us everything about, and
		// marking only the ones with pictures is what left fifteen hundred
		// episodes wearing their filenames. The old mark meant "no still", the
		// query read it as "nothing to be had".
		if _, err := e.Store.DB.Exec(`
			INSERT INTO item_value (item_id, kind, value) VALUES (?, 'episode:enriched', ?)
			ON CONFLICT DO NOTHING`, itemID, time.Now().UTC().Format(time.RFC3339)); err != nil {
			return stored, err
		}
	}
	return stored, nil
}

// nameEpisode writes the title, synopsis and air date where the row has none
// of its own. A title the scanner made from the filename counts as none; a
// title someone typed — locked, see store.Edit — is never touched.
//
// Reports whether TMDB's entry is this episode at all. Where the file names its
// own episode and TMDB's title for the same number is a different one, TMDB is
// counting seasons differently from the folders: the file's title is used, and
// TMDB's synopsis, air date and still — another episode's — are not.
func (e *Enricher) nameEpisode(itemID string, f EpisodeFacts) (bool, error) {
	own, others := e.fileTitles(itemID)
	switch store.JudgeProviderTitle(f.Name, own, others) {
	case store.TitleShifted:
		_, err := e.Store.DB.Exec(`
			UPDATE item SET name = ?, sort_name = ? WHERE id = ?
			  AND `+filenameNameClause("item")+`
			  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = item.id AND l.kind IN ('lock:name', 'lock:*'))`,
			own, own, itemID)
		return false, err
	case store.TitleGeneric:
		// "Episode 4": the file's title is the better name, the rest may stand.
		f.Name = own
	}
	if f.Name != "" {
		if _, err := e.Store.DB.Exec(`
			UPDATE item SET name = ?, sort_name = ? WHERE id = ?
			  AND (`+filenameNameClause("item")+`
			       OR EXISTS (SELECT 1 FROM item_value r WHERE r.item_id = item.id AND r.kind = '`+replaceableNameKind+`'))
			  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = item.id AND l.kind IN ('lock:name', 'lock:*'))`,
			f.Name, f.Name, itemID); err != nil {
			return true, err
		}
		if _, err := e.Store.DB.Exec(`DELETE FROM item_value WHERE item_id = ? AND kind = '`+replaceableNameKind+`'`, itemID); err != nil {
			return true, err
		}
	}
	if f.Overview != "" {
		if _, err := e.Store.DB.Exec(`
			UPDATE item SET overview = ? WHERE id = ? AND COALESCE(overview, '') = ''
			  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = item.id AND l.kind IN ('lock:overview', 'lock:*'))`,
			f.Overview, itemID); err != nil {
			return true, err
		}
	}
	if f.AirDate != "" {
		if _, err := e.Store.DB.Exec(`
			UPDATE item SET premiere_date = ? WHERE id = ? AND premiere_date IS NULL`,
			f.AirDate, itemID); err != nil {
			return true, err
		}
	}
	return true, nil
}

// fileTitles is the title this episode's file carries, and those of the other
// files in its show, for JudgeProviderTitle.
func (e *Enricher) fileTitles(itemID string) (string, []string) {
	rows, err := e.Store.DB.Query(`
		SELECT o.id, COALESCE(o.path, '') FROM item o
		JOIN item me ON me.id = ? AND o.series_id = me.series_id
		WHERE o.type = 'Episode'`, itemID)
	if err != nil {
		return "", nil
	}
	defer rows.Close()
	var own string
	var others []string
	for rows.Next() {
		var id, path string
		if rows.Scan(&id, &path) != nil {
			continue
		}
		title, ok := store.TitleFromFilename(strings.TrimSuffix(filepath.Base(path), filepath.Ext(path)))
		if !ok {
			continue
		}
		if id == itemID {
			own = title
		}
		others = append(others, title)
	}
	return own, others
}

// filenameNameClause is true where a row is still called what its file is
// called.
//
// Two shapes of the same thing. The pattern catches what the scanner builds
// for a numbered episode — Show - 1x01 - Title — and the path test catches
// everything else by asking the only question that really matters: is this
// name the file's own name? `Paper Lantern Episode 1` is neither numbered
// nor obviously a filename, and a title from a provider is better than it.
func filenameNameClause(table string) string {
	return "(" + table + ".name GLOB '* - [0-9]*x[0-9]* - *'" +
		" OR " + table + ".name GLOB '*[Ss][0-9][0-9]*[Ee][0-9][0-9]*'" +
		" OR " + table + ".path LIKE '%/' || " + table + ".name || '.%')"
}
