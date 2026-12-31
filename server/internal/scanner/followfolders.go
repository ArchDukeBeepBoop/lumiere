package scanner

import (
	"database/sql"
	"log/slog"
	"sort"

	"lumiere-server/internal/store"
)

// Files named for an earlier season than the Season folder they sit in.
//
// The filename's numbering wins at scan time (see Describe): `S02E05` under
// `Season 1` is a file in the wrong folder, and FBI's `5x03` in this library's
// Season 4 is exactly that. The other way round is not. `1x20` under `Season 2`
// is a show counted the way TMDB counts it — one long season — by a folder
// layout that splits it; `S01E01` under `Season 2` is a second part numbered
// from one. Neither is a misplaced file, and the scan cannot tell which it is,
// because the answer is in the show's other files.
//
// So this runs over whole shows, and moves a folder's strays into it only on
// evidence:
//
//   - The folder's own files agree with it (`S02E01`–`S02E07` beside `1x20`–`1x24`
//     in As a Reincarnated Aristocrat's Season 2), or the show is set to one of
//     TMDB's other orders — either says the folders, not TMDB's one long season,
//     are the seasons. The strays are counted on from the same naming in the
//     folders before: `1x20` after a Season 1 of `1x01`–`1x12` is Season 2's 8th.
//   - Or each stray repeats a name another folder already holds — two
//     `S01E01`s, Gundam SEED's and Destiny's — so the later folder's file is a
//     part numbered from one, and keeps its number in the folder's season.
//
// Without either, a show named consistently by TMDB's long season (JJK's `1x25`
// in its Season 2) keeps that numbering, which is what TMDB names it by. A move
// that would put two episodes on one number is not made.

// namedFile is an episode whose filename states a season and an episode.
type namedFile struct {
	id, library, seriesPath string
	season, episode         int // stored
	nameSeason, nameEpisode int // from the filename
	folder                  int // the Season folder it sits in, -1 without one
}

// folderMove is one stray going into its folder's season.
type folderMove struct {
	id, series, library, seriesPath string
	season, episode                 int
	restart                         bool // keeps its number; what it was named by belonged to another part
}

// inChosenOrder are the shows whose order somebody picked: their folders do not decide.
func inChosenOrder(db *sql.DB) (map[string]bool, error) {
	rows, err := db.Query(`SELECT item_id FROM item_value WHERE kind = 'tmdb:episodegroup'`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	ordered := map[string]bool{}
	for rows.Next() {
		var id string
		if err := rows.Scan(&id); err != nil {
			return nil, err
		}
		ordered[id] = true
	}
	return ordered, rows.Err()
}

// folderStrays finds the moves for every show.
func folderStrays(db *sql.DB) ([]folderMove, error) {
	ordered, err := inChosenOrder(db)
	if err != nil {
		return nil, err
	}
	rows, err := db.Query(`
		SELECT e.id, e.series_id, COALESCE(s.library_id, ''), COALESCE(s.path, ''),
		       COALESCE(e.parent_index_number, -1), COALESCE(e.index_number, -1), e.path
		FROM item e JOIN item s ON s.id = e.series_id AND s.type = 'Series'
		WHERE e.type = 'Episode' AND e.extra_type IS NULL AND e.path IS NOT NULL`)
	if err != nil {
		return nil, err
	}
	shows := map[string][]namedFile{}
	stored := map[string]map[[2]int]int{} // series → (season, episode) → how many rows hold it
	for rows.Next() {
		var f namedFile
		var series, path string
		if err := rows.Scan(&f.id, &series, &f.library, &f.seriesPath, &f.season, &f.episode, &path); err != nil {
			rows.Close()
			return nil, err
		}
		if stored[series] == nil {
			stored[series] = map[[2]int]int{}
		}
		stored[series][[2]int{f.season, f.episode}]++
		var ok bool
		if f.nameSeason, f.nameEpisode, ok = store.ParseEpisodeNumbering(path); !ok {
			continue
		}
		if f.folder, ok = folderSeason(f.seriesPath, path); !ok {
			f.folder = -1
		}
		shows[series] = append(shows[series], f)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return nil, err
	}

	var moves []folderMove
	for series, files := range shows {
		moves = append(moves, showStrays(series, files, ordered[series], stored[series])...)
	}
	return moves, nil
}

// showStrays decides one show's moves, a folder at a time.
func showStrays(series string, files []namedFile, ordered bool, stored map[[2]int]int) []folderMove {
	type key struct{ folder, nameSeason int }
	strays := map[key][]namedFile{}
	agrees := map[int]bool{}
	for _, f := range files {
		if f.folder >= 1 && f.nameSeason == f.folder {
			agrees[f.folder] = true
		}
		if f.folder > f.nameSeason && f.nameSeason >= 1 && f.season == f.nameSeason && f.episode == f.nameEpisode {
			strays[key{f.folder, f.nameSeason}] = append(strays[key{f.folder, f.nameSeason}], f)
		}
	}
	keys := make([]key, 0, len(strays))
	for k := range strays {
		keys = append(keys, k)
	}
	sort.Slice(keys, func(i, j int) bool {
		return keys[i].folder < keys[j].folder || keys[i].folder == keys[j].folder && keys[i].nameSeason < keys[j].nameSeason
	})
	claimed := map[[2]int]bool{} // places this pass has already given out
	var moves []folderMove
	for _, k := range keys {
		group := strays[k]
		sort.Slice(group, func(i, j int) bool { return group[i].nameEpisode < group[j].nameEpisode })
		// The highest number the same naming reached in the folders before.
		offset := 0
		for _, f := range files {
			if f.nameSeason == k.nameSeason && f.folder < k.folder && f.nameEpisode > offset {
				offset = f.nameEpisode
			}
		}
		// Every stray's name already held by a file of an earlier folder.
		repeats := true
		for _, s := range group {
			held := false
			for _, f := range files {
				if f.id != s.id && f.folder < k.folder && f.nameSeason == s.nameSeason && f.nameEpisode == s.nameEpisode {
					held = true
					break
				}
			}
			repeats = repeats && held
		}
		countsOn := ordered || agrees[k.folder]
		if !countsOn && !repeats {
			continue
		}
		restart := !countsOn || group[0].nameEpisode-offset < 1
		targets := map[int]bool{}
		var planned []folderMove
		clash := false
		for _, s := range group {
			episode := s.nameEpisode
			if !restart {
				episode -= offset
			}
			place := [2]int{k.folder, episode}
			if targets[episode] || stored[place] > 0 || claimed[place] {
				clash = true
				break
			}
			targets[episode] = true
			planned = append(planned, folderMove{
				id: s.id, series: series, library: s.library, seriesPath: s.seriesPath,
				season: k.folder, episode: episode, restart: restart,
			})
		}
		if !clash {
			for _, m := range planned {
				claimed[[2]int{m.season, m.episode}] = true
			}
			moves = append(moves, planned...)
		}
	}
	return moves
}

// CountFolderStrays is how many episodes still wait to go into their folder's
// season. The trial guards it at zero after the repair pass.
func CountFolderStrays(db *sql.DB) (int, error) {
	moves, err := folderStrays(db)
	return len(moves), err
}

// followSeasonFolders moves each stray into its folder's season. One that
// keeps its number gives up what it was named by, which was the earlier
// part's episode of that number; one counted on keeps it, since TMDB's long
// season named it by its own place there.
func followSeasonFolders(db *sql.DB, log *slog.Logger) (int, error) {
	moves, err := folderStrays(db)
	if err != nil || len(moves) == 0 {
		return 0, err
	}
	tx, err := db.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for _, m := range moves {
		season, err := ensureSeason(tx, m.library, m.series, Layout{Season: m.season, SeriesPath: m.seriesPath})
		if err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`
			INSERT INTO repair_log (step, item_id, season_id, parent_id, parent_index_number, at)
			SELECT 'folder', id, season_id, parent_id, parent_index_number, datetime('now') FROM item WHERE id = ?`, m.id); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET season_id = ?, parent_id = ?, parent_index_number = ?, index_number = ?
			WHERE id = ?`, season, season, m.season, m.episode, m.id); err != nil {
			return 0, err
		}
		if m.restart {
			if err := releaseBorrowed(tx, m.id); err != nil {
				return 0, err
			}
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	log.Info("repair: episodes moved into the Season folders they sit in", "episodes", len(moves))
	return len(moves), nil
}
