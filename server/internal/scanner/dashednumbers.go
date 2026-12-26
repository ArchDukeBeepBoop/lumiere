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

// Episodes that were given their season's number.
//
// `Show - Season 1 - 7 - Title.mkv` and `Show - 1 - 7 – Title.mkv` were read for
// their first number, the season's, so every file of the season became the same
// episode with the same title: 43 files of six shows, found on 2026-12-26. A file
// beside them that states no episode at all, `Show - Season 1 - Final Cut.mkv`,
// took that number too.
//
// Only a row whose episode number is exactly its season's is touched, so a number
// anyone else set is left alone.

// dashedSeason is a season set off by dashes, and what follows it.
var dashedSeason = regexp.MustCompile(`(?i)\s-\s+(?:season\s)?(\d{1,2})\s-\s+(.+)$`)

// seasonNumbered finds the rows to renumber, and those that state no episode but
// share the number with another: they lose it and take the title in the file.
func seasonNumbered(db *sql.DB) (misread []absoluteMisread, unnumbered map[string]string, err error) {
	rows, err := db.Query(`
		SELECT e.id, e.series_id, s.name, COALESCE(s.library_id, ''), COALESCE(s.path, ''), e.index_number, e.path,
		       (SELECT count(*) FROM item o WHERE o.series_id = e.series_id AND o.type = 'Episode' AND o.extra_type IS NULL
		          AND o.parent_index_number = e.parent_index_number AND o.index_number = e.index_number)
		FROM item e JOIN item s ON s.id = e.series_id AND s.type = 'Series'
		WHERE e.type = 'Episode' AND e.extra_type IS NULL AND e.path IS NOT NULL
		  AND e.index_number = e.parent_index_number`)
	if err != nil {
		return nil, nil, err
	}
	defer rows.Close()
	unnumbered = map[string]string{}
	for rows.Next() {
		var m absoluteMisread
		var show, path string
		var sharing int
		if err := rows.Scan(&m.id, &m.series, &show, &m.library, &m.seriesPath, &m.storedEpisode, &path, &sharing); err != nil {
			return nil, nil, err
		}
		m.storedSeason = m.storedEpisode
		base := strings.TrimSuffix(filepath.Base(path), filepath.Ext(path))
		match := dashedSeason.FindStringSubmatch(base)
		if match == nil {
			continue
		}
		if n, _ := strconv.Atoi(match[1]); n != m.storedSeason {
			continue
		}
		if season, episode, stated := store.ParseEpisodeNumbering(path); stated {
			if season == m.storedSeason && episode != m.storedEpisode {
				m.season, m.number = season, episode
				misread = append(misread, m)
			}
		} else if sharing > 1 {
			unnumbered[m.id] = titleWithoutShow(match[2], show)
		}
	}
	return misread, unnumbered, rows.Err()
}

// titleWithoutShow drops the show's own name from the front of a title.
func titleWithoutShow(title, show string) string {
	if len(title) > len(show) && strings.EqualFold(title[:len(show)], show) {
		if rest := strings.TrimLeft(title[len(show):], " .–-"); rest != "" && rest != title[len(show):] {
			return rest
		}
	}
	return title
}

// CountSeasonNumbered is how many rows still carry their season's number. The
// trial guards it at zero after the repair pass.
func CountSeasonNumbered(db *sql.DB) (int, error) {
	misread, unnumbered, err := seasonNumbered(db)
	return len(misread) + len(unnumbered), err
}

func renumberSeasonNumbered(db *sql.DB, log *slog.Logger) (int, error) {
	misread, unnumbered, err := seasonNumbered(db)
	if err != nil || len(misread)+len(unnumbered) == 0 {
		return 0, err
	}
	tx, err := db.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for id, title := range unnumbered {
		if _, err := tx.Exec(`
			INSERT INTO repair_log (step, item_id, season_id, parent_id, parent_index_number, at)
			SELECT 'unnumbered', id, season_id, parent_id, parent_index_number, datetime('now') FROM item WHERE id = ?`, id); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET index_number = NULL WHERE id = ?`, id); err != nil {
			return 0, err
		}
		if err := releaseBorrowed(tx, id); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET name = ?, sort_name = ? WHERE id = ?
			AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = ? AND l.kind IN ('lock:*', 'lock:name'))`,
			title, title, id, id); err != nil {
			return 0, err
		}
	}
	if err := tx.Commit(); err != nil {
		return 0, err
	}
	moved, held, err := moveMisreads(db, "dashed", misread)
	if err != nil {
		return 0, err
	}
	log.Info("repair: episodes given their own numbers, not their season's",
		"episodes", moved, "unnumbered", len(unnumbered), "heldBack", held)
	return moved + len(unnumbered), nil
}

// renumberMisreads corrects both ways a file's number was misread.
func renumberMisreads(db *sql.DB, log *slog.Logger) (int, error) {
	absolute, err := renumberAbsoluteMisreads(db, log)
	if err != nil {
		return 0, err
	}
	dashed, err := renumberSeasonNumbered(db, log)
	return absolute + dashed, err
}
