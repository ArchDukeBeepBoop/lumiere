package scanner

import (
	"database/sql"
	"log/slog"
	"path/filepath"
	"regexp"
	"strings"
)

// Shows joined because one folder's name begins another's: "Dark" took in
// "Dark Matter". The merge that did it is fixed (see splityears.go), but the
// split there needs a year in the folders' names, and these have none.
//
// Told apart from a season in a folder of its own by the numbers: a folder
// most of whose episodes hold a number the show's own folder already has is
// another show. "OniAi (Oniichan dakedo…)" beside "OniAi" is a second copy
// under a longer name, and stays.

type folderEpisode struct {
	yearEpisode
	path     string
	number   [2]int // season, episode
	numbered bool
}

type folderShow struct {
	library, name, path string
	folders             map[string][]folderEpisode
}

// showFolders is every show's episodes by the show folder their files are in.
func showFolders(db *sql.DB) (map[string]*folderShow, error) {
	rows, err := db.Query(`
		SELECT e.id, e.path, s.id, COALESCE(e.parent_index_number, -1), COALESCE(e.index_number, -1),
		       COALESCE(season.name, ''), root.path, s.library_id, s.name, COALESCE(s.path, ''), e.date_created
		FROM item e
		JOIN item s ON s.id = e.series_id AND s.type = 'Series'
		JOIN item root ON root.id = s.library_id
		LEFT JOIN item season ON season.id = e.parent_id AND season.type = 'Season'
		WHERE e.type = 'Episode' AND e.extra_type IS NULL AND e.path <> '' AND root.path <> ''
		ORDER BY e.path`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	shows := map[string]*folderShow{}
	for rows.Next() {
		var e folderEpisode
		var id, root string
		var number int
		var sh folderShow
		if err := rows.Scan(&e.id, &e.path, &id, &e.season, &number, &e.seasonName, &root,
			&sh.library, &sh.name, &sh.path, &e.created); err != nil {
			return nil, err
		}
		rel, err := filepath.Rel(root, e.path)
		if err != nil || strings.HasPrefix(rel, "..") {
			continue
		}
		e.number, e.numbered = [2]int{e.season, number}, number >= 0
		if shows[id] == nil {
			sh.folders = map[string][]folderEpisode{}
			shows[id] = &sh
		}
		folder := filepath.Join(root, strings.SplitN(rel, string(filepath.Separator), 2)[0])
		shows[id].folders[folder] = append(shows[id].folders[folder], e)
	}
	return shows, rows.Err()
}

var notLetters = regexp.MustCompile(`[^\p{L}\p{N}]+`)

func plainName(s string) string { return notLetters.ReplaceAllString(strings.ToLower(s), "") }

// namedOn says a folder's name is another's with more title after it.
func namedOn(short, long string) bool {
	rest, ok := strings.CutPrefix(filepath.Base(long), filepath.Base(short))
	rest = strings.TrimSpace(rest)
	return ok && short != "" && plainName(rest) != "" && !strings.HasPrefix(rest, "(") && !strings.HasPrefix(rest, "[")
}

func sharedNumbers(a, b []folderEpisode) int {
	held := map[[2]int]bool{}
	for _, e := range b {
		held[e.number] = e.numbered
	}
	n := 0
	for _, e := range a {
		if e.numbered && held[e.number] {
			n++
		}
	}
	return n
}

// splitNamedOnFolders files such shows apart; returns how many it made. The
// show keeps the folder it is named for, so "Dark" matched as Dark Matter
// leaves that match with Dark Matter, and Dark is named afresh.
func splitNamedOnFolders(db *sql.DB, log *slog.Logger) (int, error) {
	shows, err := showFolders(db)
	if err != nil {
		return 0, err
	}
	made := 0
	for id, sh := range shows {
		for folder, episodes := range sh.folders {
			own := sh.folders[sh.path]
			if folder == sh.path || !namedOn(sh.path, folder) || 2*sharedNumbers(episodes, own) <= len(episodes) {
				continue
			}
			leaving, moved := folder, episodes
			if name := plainName(sh.name); name == plainName(filepath.Base(folder)) && name != plainName(filepath.Base(sh.path)) {
				leaving, moved = sh.path, own
				if _, err := db.Exec(`UPDATE item SET path = ? WHERE id = ?`, folder, id); err != nil {
					return made, err
				}
			}
			list := make([]yearEpisode, len(moved))
			for i, e := range moved {
				list[i] = e.yearEpisode
			}
			if err := splitOff(db, sh.library, filepath.Base(leaving), 0, leaving, list); err != nil {
				return made, err
			}
			if err := release(db, moved); err != nil {
				return made, err
			}
			dropEmptySeasons(db, id)
			made++
			log.Info("repair: a show filed apart from one whose name begins the same", "folder", leaving)
			break // its folders have changed; the next pass sees any other
		}
	}
	return made, nil
}

// returnToFolders moves episodes in one show's folder that were filed under
// another show, where the show the folder belongs to has room for them.
func returnToFolders(db *sql.DB, log *slog.Logger) (int, error) {
	shows, err := showFolders(db)
	if err != nil {
		return 0, err
	}
	owner := map[string]string{}
	for id, sh := range shows {
		if sh.path != "" {
			owner[sh.path] = id
		}
	}
	moved := 0
	for id, sh := range shows {
		for folder, episodes := range sh.folders {
			home := owner[folder]
			if folder == sh.path || home == "" || home == id || shows[home].library != sh.library ||
				sharedNumbers(episodes, shows[home].folders[folder]) > 0 {
				continue
			}
			tx, err := db.Begin()
			if err != nil {
				return moved, err
			}
			for _, e := range episodes {
				season, err := ensureSeason(tx, sh.library, home, Layout{Season: e.season, SeriesPath: folder})
				if err == nil {
					_, err = tx.Exec(`UPDATE item SET parent_id = ?, season_id = ?, series_id = ?, series_name = ? WHERE id = ?`,
						season, season, home, shows[home].name, e.id)
				}
				if err != nil {
					tx.Rollback()
					return moved, err
				}
			}
			if err := tx.Commit(); err != nil {
				return moved, err
			}
			if err := release(db, episodes); err != nil {
				return moved, err
			}
			dropEmptySeasons(db, id)
			moved += len(episodes)
			log.Info("repair: episodes returned to the show whose folder they are in", "folder", folder, "episodes", len(episodes))
		}
	}
	return moved, nil
}

// untangleShows files joined shows apart, by their folders' years and then by
// their names, and returns how much changed.
func untangleShows(db *sql.DB, log *slog.Logger) (int, error) {
	total := 0
	for _, step := range []func(*sql.DB, *slog.Logger) (int, error){unfoldFolderShows, splitYearFolders, splitNamedOnFolders, returnToFolders} {
		n, err := step(db, log)
		total += n
		if err != nil {
			return total, err
		}
	}
	return total, nil
}

// release gives up what the episodes were named with as another show's.
func release(db *sql.DB, episodes []folderEpisode) error {
	tx, err := db.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	for _, e := range episodes {
		if err := releaseBorrowed(tx, e.id); err != nil {
			return err
		}
	}
	return tx.Commit()
}

// CountJoinedShows is how many shows are still filed inside one whose name
// begins theirs. The trial guards it at zero after the repair pass.
func CountJoinedShows(db *sql.DB) (int, error) {
	shows, err := showFolders(db)
	n := 0
	for _, sh := range shows {
		for folder, episodes := range sh.folders {
			if folder != sh.path && namedOn(sh.path, folder) && 2*sharedNumbers(episodes, sh.folders[sh.path]) > len(episodes) {
				n++
			}
		}
	}
	return n, err
}
