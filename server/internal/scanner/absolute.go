package scanner

import (
	"database/sql"
	"log/slog"
	"path/filepath"
	"regexp"
	"strconv"
	"strings"

	"lumiere-server/internal/store"
)

// Absolute episode numbers the Jellyfin import read as a season and an episode.
//
// Long-running anime number their files from the first episode — `One Piece -
// 401 - No Escape!?.mkv`, `Detective Conan - 0022 - The Hotel Party Murder
// Case.mkv` — and Jellyfin read three digits as one of season and two of
// episode, four as two and two: 401 became S4E01, 0022 the 22nd special. The
// import kept those numbers, and the scanner, which reads such a file as its
// folder's season and the number on it, never revisits a row it already has.
// TMDB numbers these shows the same way the scanner does — One Piece's Sabaody
// Archipelago is season 11, episodes 382–407; Conan is one season of 1,221.
// 2,159 episodes of four shows here, Conan's first ninety-nine and Shippūden's
// first hundred filed as Specials, each titled, dated and described as the
// episode its wrong number pointed at.
//
// Only a row whose numbers are exactly that misreading of its file's number —
// season = number / 100, episode = number % 100 — is renumbered, so a number
// anyone or anything else set is left alone. It moves to the season its folder
// names, takes the file's number, and gives up what it borrowed from the wrong
// episode (see releaseBorrowed), so the naming pass names it as a new file.

// bareAbsolute is a number of three or four digits standing alone between
// dashes, or ending the name: the absolute numbering of a long-running show,
// `Show - 401 - Title`. Alone, because a number that begins a title is the
// title's — Psych's special `… - 100 Clues - Alternate Ending` read as episode
// 100 with the first version of this.
var bareAbsolute = regexp.MustCompile(`\s-\s(\d{3,4})(?:\s-\s|\s*$)`)

// absoluteMisread is one row to renumber: where it is, and where it goes.
type absoluteMisread struct {
	id, series, library, seriesPath string
	storedSeason, storedEpisode     int
	season, number                  int
}

// absoluteMisreads finds the rows holding Jellyfin's reading of an absolute
// number, and the season and number the scanner reads instead.
func absoluteMisreads(db *sql.DB) ([]absoluteMisread, error) {
	rows, err := db.Query(`
		SELECT e.id, e.series_id, COALESCE(s.library_id, ''), COALESCE(s.path, ''),
		       e.parent_index_number, e.index_number, e.path
		FROM item e JOIN item s ON s.id = e.series_id AND s.type = 'Series'
		WHERE e.type = 'Episode' AND e.extra_type IS NULL AND e.path IS NOT NULL
		  AND e.parent_index_number IS NOT NULL AND e.index_number IS NOT NULL`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var found []absoluteMisread
	for rows.Next() {
		var m absoluteMisread
		var path string
		if err := rows.Scan(&m.id, &m.series, &m.library, &m.seriesPath, &m.storedSeason, &m.storedEpisode, &path); err != nil {
			return nil, err
		}
		storedSeason, storedEpisode := m.storedSeason, m.storedEpisode
		if _, _, explicit := store.ParseEpisodeNumbering(path); explicit {
			continue
		}
		if _, special := store.ParseSpecial(path); special {
			continue // a special's number is its own; see seatNamedSpecials
		}
		base := strings.TrimSuffix(filepath.Base(path), filepath.Ext(path))
		match := bareAbsolute.FindStringSubmatch(base)
		if match == nil {
			continue
		}
		number, err := strconv.Atoi(match[1])
		if err != nil || number <= 0 {
			continue
		}
		if storedSeason != number/100 || storedEpisode != number%100 {
			continue // not Jellyfin's misreading: someone else's number
		}
		season, ok := folderSeason(m.seriesPath, path)
		if !ok || season < 0 || (season == storedSeason && number == storedEpisode) {
			continue
		}
		m.season, m.number = season, number
		found = append(found, m)
	}
	return found, rows.Err()
}

// folderSeason is the season the nearest season folder between the show's
// folder and the file names.
func folderSeason(seriesPath, path string) (int, bool) {
	relative := path
	if seriesPath != "" && strings.HasPrefix(path, seriesPath+"/") {
		relative = strings.TrimPrefix(path, seriesPath+"/")
	}
	parts := strings.Split(relative, "/")
	for i := len(parts) - 2; i >= 0; i-- {
		if season, ok := seasonNumber(parts[i]); ok {
			return season, true
		}
	}
	return 0, false
}

// CountAbsoluteMisreads is how many rows still hold that misreading. The trial
// guards it at zero after the repair pass.
func CountAbsoluteMisreads(db *sql.DB) (int, error) {
	found, err := absoluteMisreads(db)
	return len(found), err
}

// AbsoluteMisreadSeries is the shows with a row still holding that misreading.
// Their gaps were hidden by it, so the trial leaves them out of MissingEpisodes
// on both sides: Detective Conan, 617 of 1,151 episodes on disk, went from none
// missing to 559 — the count becoming honest, not a pass doing damage.
func AbsoluteMisreadSeries(db *sql.DB) ([]string, error) {
	found, err := absoluteMisreads(db)
	seen := map[string]bool{}
	var series []string
	for _, m := range found {
		if !seen[m.series] {
			seen[m.series] = true
			series = append(series, m.series)
		}
	}
	return series, err
}

// unmovable is the misreads that cannot move without putting two episodes on
// one number. They move together, so a place another misread is leaving is
// free — Conan's 0001 takes Season 1's first as 0101, misread as S1E01, leaves
// it for its own 101st — but a place an episode staying put holds is not, and
// nor is one two of them want. One held back keeps its place, which may in
// turn hold back whichever wanted that, so it runs until nothing changes.
func unmovable(db *sql.DB, found []absoluteMisread) map[string]bool {
	type place struct {
		series         string
		season, number int
	}
	moving := map[string]bool{}
	wanted := map[place]int{}
	for _, m := range found {
		moving[m.id] = true
		wanted[place{m.series, m.season, m.number}]++
	}
	held := map[string]bool{}
	for _, m := range found {
		if wanted[place{m.series, m.season, m.number}] > 1 {
			held[m.id] = true
			continue
		}
		rows, err := db.Query(`SELECT id FROM item WHERE series_id = ? AND type = 'Episode' AND extra_type IS NULL
			AND parent_index_number = ? AND index_number = ?`, m.series, m.season, m.number)
		if err != nil {
			held[m.id] = true
			continue
		}
		for rows.Next() {
			var id string
			if rows.Scan(&id) == nil && id != m.id && !moving[id] {
				held[m.id] = true
			}
		}
		rows.Close()
		if rows.Err() != nil {
			held[m.id] = true
		}
	}
	for changed := true; changed; {
		changed = false
		stays := map[place]bool{}
		for _, m := range found {
			if held[m.id] {
				stays[place{m.series, m.storedSeason, m.storedEpisode}] = true
			}
		}
		for _, m := range found {
			if !held[m.id] && stays[place{m.series, m.season, m.number}] {
				held[m.id] = true
				changed = true
			}
		}
	}
	return held
}

// renumberAbsoluteMisreads moves each misread row to its folder's season and
// its file's number, all in one transaction. One that would share a number is
// left as it is, and counted in the log.
func renumberAbsoluteMisreads(db *sql.DB, log *slog.Logger) (int, error) {
	found, err := absoluteMisreads(db)
	if err != nil || len(found) == 0 {
		return 0, err
	}
	moved, held, err := moveMisreads(db, "absolute", found)
	if err == nil {
		log.Info("repair: absolute episode numbers read as the files give them", "episodes", moved, "heldBack", held)
	}
	return moved, err
}

// moveMisreads gives each row its season and number, all in one transaction,
// except any that would share a number with another. Returns how many moved and
// how many were held back.
func moveMisreads(db *sql.DB, step string, found []absoluteMisread) (int, int, error) {
	held := unmovable(db, found)
	tx, err := db.Begin()
	if err != nil {
		return 0, 0, err
	}
	defer tx.Rollback()
	moved := 0
	for _, m := range found {
		if held[m.id] {
			continue
		}
		season, err := ensureSeason(tx, m.library, m.series, Layout{Season: m.season, SeriesPath: m.seriesPath})
		if err != nil {
			return 0, 0, err
		}
		if _, err := tx.Exec(`
			INSERT INTO repair_log (step, item_id, season_id, parent_id, parent_index_number, at)
			SELECT ?, id, season_id, parent_id, parent_index_number, datetime('now') FROM item WHERE id = ?`, step, m.id); err != nil {
			return 0, 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET season_id = ?, parent_id = ?, parent_index_number = ?, index_number = ?
			WHERE id = ?`, season, season, m.season, m.number, m.id); err != nil {
			return 0, 0, err
		}
		if err := releaseBorrowed(tx, m.id); err != nil {
			return 0, 0, err
		}
		moved++
	}
	if err := tx.Commit(); err != nil {
		return 0, 0, err
	}
	return moved, len(held), nil
}

// releaseBorrowed gives up what an episode was named, dated and described with
// under a number that was not its own, so the naming pass treats it as a new
// file: the file's own name, no synopsis or air date, no credits, and none of
// the marks saying it had been asked about. A field someone locked stays.
//
// The picture stays until the naming pass fetches the right one over it, which
// it does wherever TMDB knows the episode: dropping it left 306 episodes blank
// in the trial, and a blank tile is not better than a frame of the wrong week.
func releaseBorrowed(tx *sql.Tx, id string) error {
	var path string
	if err := tx.QueryRow(`SELECT COALESCE(path, '') FROM item WHERE id = ?`, id).Scan(&path); err != nil {
		return err
	}
	name := displayName(Found{Path: path, Layout: Layout{Kind: KindEpisode}})
	unlocked := func(field string) string {
		return `NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = ? AND l.kind IN ('lock:*', 'lock:` + field + `'))`
	}
	for _, step := range []struct {
		query string
		args  []any
	}{
		{`UPDATE item SET name = ?, sort_name = ? WHERE id = ? AND ` + unlocked("name"), []any{name, name, id, id}},
		{`INSERT INTO item_value (item_id, kind, value) SELECT ?, 'name:replaceable', '' WHERE ` + unlocked("name") +
			` ON CONFLICT DO NOTHING`, []any{id, id}},
		{`UPDATE item SET overview = NULL WHERE id = ? AND ` + unlocked("overview"), []any{id, id}},
		{`UPDATE item SET premiere_date = NULL WHERE id = ? AND ` + unlocked("premieredate"), []any{id, id}},
		{`DELETE FROM person WHERE item_id = ? AND ` + unlocked("people"), []any{id, id}},
		{`DELETE FROM item_value WHERE item_id = ? AND kind IN ('episode:enriched', 'provider:none', 'credits:asked')`, []any{id}},
	} {
		if _, err := tx.Exec(step.query, step.args...); err != nil {
			return err
		}
	}
	return nil
}
