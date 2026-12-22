package store

import (
	"path/filepath"
	"strings"
)

// CorrectProviderTitles puts the file's own title back where the naming pass
// wrote another episode's, or a placeholder.
//
// The pass matches TMDB's listing by number. Where TMDB orders a show
// differently from its folders — Firefly in broadcast order against DVD-order
// files, Ascendance of a Bookworm's seasons counted differently — every title,
// synopsis and still in the season belongs to some other episode. 536 episodes
// in 50 shows here. Another 932 were called "Episode 4" by TMDB while their
// files carried a real title. See JudgeProviderTitle.
//
// Shifted: the file's title, the synopsis goes, and the provider's still is
// marked for a frame of the file to replace — they describe another episode. Generic: only the title changes. Locked
// fields are never touched, and every rename keeps the old name beside it in
// `name:before-file-title`, so UndoFileTitles reverses this too.
func (s *Store) CorrectProviderTitles() (shifted, generic int, err error) {
	rows, err := s.DB.Query(`
		SELECT id, COALESCE(series_id, ''), name, path,
		       EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = i.id AND l.kind IN ('lock:name', 'lock:*')),
		       EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = i.id AND l.kind IN ('lock:overview', 'lock:*'))
		FROM item i
		WHERE type = 'Episode' AND extra_type IS NULL AND path IS NOT NULL`)
	if err != nil {
		return 0, 0, err
	}
	type episode struct {
		id, name, own              string
		nameLocked, overviewLocked bool
	}
	bySeries := map[string][]episode{}
	for rows.Next() {
		var e episode
		var series, path string
		if err := rows.Scan(&e.id, &series, &e.name, &path, &e.nameLocked, &e.overviewLocked); err != nil {
			rows.Close()
			return 0, 0, err
		}
		e.own, _ = TitleFromFilename(strings.TrimSuffix(filepath.Base(path), filepath.Ext(path)))
		bySeries[series] = append(bySeries[series], e)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, 0, err
	}

	tx, err := s.DB.Begin()
	if err != nil {
		return 0, 0, err
	}
	defer tx.Rollback()
	for series, episodes := range bySeries {
		if series == "" {
			continue
		}
		var others []string
		for _, e := range episodes {
			if e.own != "" {
				others = append(others, e.own)
			}
		}
		for _, e := range episodes {
			// Nothing better to offer: a file called "Episode 32" is no title.
			if e.own == "" || e.own == e.name || genericTitle.MatchString(e.own) || e.nameLocked {
				continue
			}
			// Still the filename — Bookworm's third and fourth seasons, which
			// TMDB had no entries for — is a placeholder like any other.
			verdict := TitleGeneric
			// So is a whole filename ending in its own title: `Show - Special 1 - Side Story`.
			if !looksUnnamed(e.name) && !(e.name != e.own && strings.HasSuffix(e.name, " - "+e.own)) {
				verdict = JudgeProviderTitle(e.name, e.own, others)
			}
			if verdict == TitleMatches {
				continue
			}
			if _, err := tx.Exec(`INSERT OR REPLACE INTO item_value (item_id, kind, value) VALUES (?, 'name:before-file-title', ?)`, e.id, e.name); err != nil {
				return 0, 0, err
			}
			if _, err := tx.Exec(`UPDATE item SET name = ?, sort_name = ? WHERE id = ?`, e.own, e.own, e.id); err != nil {
				return 0, 0, err
			}
			if verdict == TitleGeneric {
				generic++
				continue
			}
			shifted++
			if !e.overviewLocked {
				if _, err := tx.Exec(`UPDATE item SET overview = NULL WHERE id = ?`, e.id); err != nil {
					return 0, 0, err
				}
			}
			// The provider's still stays on screen until a frame of this file
			// replaces it — marked, not deleted, so no tile goes blank in the
			// meantime. See media.Frames, which treats a marked still as bare.
			if _, err := tx.Exec(`
				INSERT OR REPLACE INTO item_value (item_id, kind, value)
				SELECT item_id, 'still:other-episode', '1' FROM image
				WHERE item_id = ? AND kind = 'Primary' AND path LIKE '%/images/metadata/%'`, e.id); err != nil {
				return 0, 0, err
			}
		}
	}
	return shifted, generic, tx.Commit()
}
