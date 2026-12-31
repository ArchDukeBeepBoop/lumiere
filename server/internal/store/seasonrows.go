package store

import (
	"database/sql"
	"path/filepath"
	"regexp"
	"sort"
	"strconv"
	"strings"

	"lumiere-server/internal/safefs"
)

// One season, one row. The import kept the row of a season folder that was renamed beside the
// row of the folder it became, so One Piece listed ten seasons twice, one of each pair empty;
// and it read "Season 1 - 1st GIG" as season 11.

// seasonRow is a season, and what is filed in it.
type seasonRow struct {
	id, show, name, path string
	number               int
	named                bool           // by somebody, and to stay so
	files                int            // episodes and extras
	holds                map[int]bool   // its episodes' numbers
	loose                bool           // one of them has none
	in                   map[string]int // the folders its files are in
}

// seasonRows are the seasons that share their show and their number with another.
func (s *Store) seasonRows() ([][]*seasonRow, error) {
	rows, err := s.DB.Query(`SELECT z.id, z.parent_id, z.name, COALESCE(z.path, ''), z.index_number,
		EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = z.id AND l.kind IN ('lock:name', 'lock:*')),
		e.index_number, COALESCE(e.path, ''), COALESCE(e.extra_type, ''), e.id IS NOT NULL
		FROM item z LEFT JOIN item e ON e.parent_id = z.id
		WHERE z.type = 'Season' AND EXISTS (SELECT 1 FROM item o WHERE o.type = 'Season'
			AND o.parent_id = z.parent_id AND o.index_number = z.index_number AND o.id <> z.id)
		ORDER BY z.parent_id, z.index_number, z.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out [][]*seasonRow
	var last *seasonRow
	for rows.Next() {
		r := seasonRow{holds: map[int]bool{}, in: map[string]int{}}
		var number sql.NullInt64
		var file, extra string
		var held bool
		if err := rows.Scan(&r.id, &r.show, &r.name, &r.path, &r.number, &r.named, &number, &file, &extra, &held); err != nil {
			return nil, err
		}
		if last == nil || last.id != r.id {
			if last == nil || last.show != r.show || last.number != r.number {
				out = append(out, nil)
			}
			last = &r
			out[len(out)-1] = append(out[len(out)-1], last)
		}
		if !held {
			continue
		}
		last.files++
		last.in[filepath.Dir(file)]++
		if number.Valid && extra == "" {
			last.holds[int(number.Int64)] = true
		} else if extra == "" {
			last.loose = true
		}
	}
	return out, rows.Err()
}

// joins says whether two rows are one season: one of them is empty, or no episode number is in
// both. Two cuts of a season, and two parts that each start at 1, stay apart, and so does one
// somebody named.
func (r *seasonRow) joins(o *seasonRow) bool {
	if o.files == 0 {
		return true
	}
	if r.loose || o.loose || r.named || o.named {
		return false
	}
	for n := range o.holds {
		if r.holds[n] {
			return false
		}
	}
	return true
}

// seasonFold is one row going into another.
type seasonFold struct {
	from, into *seasonRow
}

func (s *Store) seasonFolds() ([]seasonFold, error) {
	groups, err := s.seasonRows()
	if err != nil {
		return nil, err
	}
	var folds []seasonFold
	for _, g := range groups {
		sort.SliceStable(g, func(i, j int) bool { return g[i].files > g[j].files })
		var kept []*seasonRow
		for _, r := range g {
			into := -1
			for i, k := range kept {
				if k.joins(r) {
					into = i
					break
				}
			}
			if into < 0 {
				kept = append(kept, r)
				continue
			}
			for n := range r.holds {
				kept[into].holds[n] = true
			}
			for dir, n := range r.in {
				kept[into].in[dir] += n
			}
			folds = append(folds, seasonFold{r, kept[into]})
		}
	}
	return folds, nil
}

// CountDoubledSeasons is how many are left. The trial guards it at zero.
func (s *Store) CountDoubledSeasons() (int, error) {
	folds, err := s.seasonFolds()
	return len(folds), err
}

// FoldSeasons makes one row of a season that has two, and returns how many went.
func (s *Store) FoldSeasons() (int, error) {
	folds, err := s.seasonFolds()
	if err != nil || len(folds) == 0 {
		return 0, err
	}
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for _, f := range folds {
		if err := foldSeason(tx, f.from, f.into); err != nil {
			return 0, err
		}
	}
	return len(folds), tx.Commit()
}

func foldSeason(tx *sql.Tx, from, into *seasonRow) error {
	run := func(q string, args ...any) error {
		_, err := tx.Exec(q, args...)
		return err
	}
	for _, step := range []error{
		run(`INSERT INTO repair_log (step, item_id, season_id, parent_id, parent_index_number, at)
			SELECT 'one season', id, season_id, parent_id, parent_index_number, datetime('now') FROM item
			WHERE parent_id = ?1 OR season_id = ?1`, from.id),
		run(`UPDATE item SET season_id = ?2, season_name = NULL WHERE season_id = ?1`, from.id, into.id),
		run(`UPDATE item SET parent_id = ?2 WHERE parent_id = ?1`, from.id, into.id),
		// "Nothing was found for it" was said of the other row.
		run(`DELETE FROM item_value WHERE item_id = ? AND kind IN ('provider:none', 'season:anilist')`, from.id),
		moveChildRows(tx, from.id, into.id),
		ReplaceMember(tx, from.id, into.id),
		run(`DELETE FROM item WHERE id = ?`, from.id),
	} {
		if step != nil {
			return step
		}
	}
	if from.named && !into.named {
		if err := run(`UPDATE item SET name = ?1, sort_name = ?1 WHERE id = ?2`, from.name, into.id); err != nil {
			return err
		}
		into.name, into.named = from.name, true
	}
	// The folder that is there, for the one that was renamed.
	if into.in[from.path] > 0 && (into.path == "" || into.in[into.path] == 0 && safefs.Gone(into.path)) {
		into.path = from.path
		return run(`UPDATE item SET path = ? WHERE id = ?`, into.path, into.id)
	}
	return nil
}

// seasonFolderNumber is the number a season's folder starts with: 1 in "Season 1 - 1st GIG".
var seasonFolderNumber = regexp.MustCompile(`(?i)^(?:season|series|s)[\s._-]*(\d{1,3})(?:\D|$)`)

// misnumberedSeasons are those whose folder and every episode say one number, and the row
// another: its right number, by id.
func (s *Store) misnumberedSeasons() (map[string]int, error) {
	rows, err := s.DB.Query(`SELECT z.id, z.path, min(e.parent_index_number)
		FROM item z JOIN item e ON e.season_id = z.id AND e.type = 'Episode' AND e.extra_type IS NULL
		WHERE z.type = 'Season' AND COALESCE(z.path, '') <> '' AND z.index_number IS NOT NULL
		GROUP BY z.id
		HAVING count(*) = count(e.parent_index_number) AND min(e.parent_index_number) = max(e.parent_index_number)
		   AND min(e.parent_index_number) <> z.index_number`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := map[string]int{}
	for rows.Next() {
		var id, path string
		var number int
		if err := rows.Scan(&id, &path, &number); err != nil {
			return nil, err
		}
		if m := seasonFolderNumber.FindStringSubmatch(filepath.Base(path)); m != nil && strings.TrimLeft(m[1], "0") == strconv.Itoa(number) {
			out[id] = number
		}
	}
	return out, rows.Err()
}

// CountMisnumberedSeasons is how many are left. The trial guards it at zero.
func (s *Store) CountMisnumberedSeasons() (int, error) {
	wrong, err := s.misnumberedSeasons()
	return len(wrong), err
}

// RenumberSeasons gives those their number, and the name that goes with it. Looked up under
// the wrong number, they found nothing: they are asked about again.
func (s *Store) RenumberSeasons() (int, error) {
	wrong, err := s.misnumberedSeasons()
	if err != nil || len(wrong) == 0 {
		return 0, err
	}
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for id, number := range wrong {
		for _, step := range []struct {
			q    string
			args []any
		}{
			{`UPDATE item SET season_name = NULL WHERE season_id = ?`, []any{id}},
			{`UPDATE item SET name = ?2, sort_name = ?2 WHERE id = ?1 AND name = 'Season ' || index_number
				AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = ?1 AND l.kind IN ('lock:name', 'lock:*'))`,
				[]any{id, "Season " + strconv.Itoa(number)}},
			{`UPDATE item SET index_number = ? WHERE id = ?`, []any{number, id}},
			{`DELETE FROM item_value WHERE item_id = ? AND kind IN ('provider:none', 'season:anilist')`, []any{id}},
		} {
			if _, err := tx.Exec(step.q, step.args...); err != nil {
				return 0, err
			}
		}
	}
	return len(wrong), tx.Commit()
}
