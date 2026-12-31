package scanner

import (
	"database/sql"
	"path/filepath"
	"slices"
	"strings"

	"lumiere-server/internal/store"
)

// videosOf reads them. One that left and came back is there once.
func (s *Scanner) videosOf(libraryID, root string) (*videos, error) {
	v := &videos{root: root, folders: map[string]string{}, standing: map[string]bool{}}
	if err := store.ForgetOldGoneFiles(s.Store.DB); err != nil {
		return nil, err
	}
	names := map[string]string{}
	shows, err := s.Store.DB.Query(`SELECT id, name, COALESCE(path, '') FROM item WHERE type = 'Series'`)
	if err != nil {
		return nil, err
	}
	defer shows.Close()
	for shows.Next() {
		var id, name, path string
		if err := shows.Scan(&id, &name, &path); err != nil {
			return nil, err
		}
		names[id], v.folders[id] = name, path
	}
	if err := shows.Err(); err != nil {
		return nil, err
	}
	rows, err := s.Store.DB.Query(`
		SELECT id, path, type, name, COALESCE(series_id, ''), COALESCE(series_name, ''), COALESCE(date_created, ''),
		       COALESCE(parent_index_number, -1), COALESCE(index_number, 0), extra_type IS NOT NULL, 0, rowid, COALESCE(runtime_ticks, 0) / 10000000.0, COALESCE(size, 0)
		FROM item WHERE library_id = ?1 AND is_folder = 0 AND path <> '' AND type IN ('Movie', 'Episode', 'Video')
		UNION ALL
		SELECT id, path, type, '', COALESCE(series_id, ''), COALESCE(series_name, ''), COALESCE(date_created, ''),
		       COALESCE(season, -1), COALESCE(episode, 0), extra_type IS NOT NULL, 1, 0, runtime_ticks / 10000000.0, COALESCE(size, 0)
		FROM gone_file g WHERE library_id = ?1 AND NOT EXISTS (SELECT 1 FROM item i WHERE i.id = g.id OR i.path = g.path)`, libraryID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		k, called := &kept{}, ""
		if err := rows.Scan(&k.id, &k.path, &k.typ, &k.name, &k.show, &called, &k.added,
			&k.season, &k.episode, &k.extra, &k.gone, &k.row, &k.seconds, &k.bytes); err != nil {
			return nil, err
		}
		if k.typ == "Episode" {
			folder, year := "", 0
			if within, err := filepath.Rel(root, k.path); err == nil {
				folder, year = CleanTitle(strings.SplitN(within, "/", 2)[0])
			}
			k.shows, k.year = []string{plain(called), plain(names[k.show]), plain(folder)}, year
		}
		v.all = append(v.all, k)
	}
	return v, rows.Err()
}

// oldestFirst: of two that made way for one file, the title there longest is the one it takes.
func (v *videos) oldestFirst(paths []string) {
	rows := make(map[string]int, len(v.all))
	for _, k := range v.all {
		rows[k.path] = k.row
	}
	slices.SortFunc(paths, func(a, b string) int { return rows[a] - rows[b] })
}

func (v *videos) at(path string) *kept {
	for _, k := range v.all {
		if k.path == path {
			return k
		}
	}
	return nil
}

// recogniseAll gives files just added, or read for the first time, the day of the video they are
// a copy of. One that is gone hands over its place as well, and its id: a phone's download and a
// collection go by that.
func (s *Scanner) recogniseAll(libraryID, root string, files []Found) error {
	if len(files) == 0 {
		return nil
	}
	have, err := s.videosOf(libraryID, root)
	if err != nil {
		return err
	}
	for _, file := range files {
		if one := have.at(file.Path); one != nil {
			if err := s.recognise(have, one); err != nil {
				return err
			}
		}
	}
	return nil
}

func (s *Scanner) recognise(have *videos, one *kept) error {
	added := one.added
	// The same number alone is not enough beside one that is still there.
	if k := have.like(one, func(k *kept, kin kinship) bool { return !k.gone && kin != sameNumber }); k != nil && k.added != "" {
		added = min(added, k.added)
	}
	old := have.like(one, func(k *kept, _ kinship) bool { return k.gone })
	if old != nil && old.added != "" {
		added = min(added, old.added)
	}
	if old == nil && added == one.added {
		return nil
	}
	err := withTx(s.Store.DB, func(tx *sql.Tx) error {
		if _, err := tx.Exec(`UPDATE item SET date_created = ? WHERE id = ?`, added, one.id); err != nil || old == nil {
			return err
		}
		if err := store.ReturnAs(tx, one.id, old.id); err != nil {
			return err
		}
		var id string // the old one, unless that is held
		if err := tx.QueryRow(`SELECT id FROM item WHERE path = ?`, one.path).Scan(&id); err != nil {
			return err
		}
		return store.NoteReplaced(tx, id, old.bytes, one.bytes)
	})
	if err != nil {
		return err
	}
	if old != nil {
		old.path, old.gone = one.path, false // it is back, and no other file is it
	}
	one.added = added
	s.Log.Info("scan: another copy of a video the library had", "item", one.id, "back", old != nil)
	return nil
}

// replaced finds the file that took the place of one that went, and gives it the title. False
// where there is none, or where it has an older title: then only what was watched is added to it.
func (s *Scanner) replaced(have *videos, seen map[string]bool, new func(string) bool, path string) (by string, ok bool) {
	went := have.at(path)
	if went == nil {
		return "", false
	}
	k := have.like(went, func(k *kept, kin kinship) bool {
		return !k.gone && seen[k.path] && (kin != sameNumber || new(k.path) || k.name == went.name)
	})
	if k == nil {
		return "", false
	}
	var err error
	if k.taken || k.row < went.row {
		err = withTx(s.Store.DB, func(tx *sql.Tx) error { return store.TakePlaceOf(tx, went.id, k.id) })
	} else if err = s.adoptMove(went.id, k.path); err == nil {
		k.id, k.taken, ok = went.id, true, true
		s.Log.Info("scan: a file took another's place", "item", went.id)
	}
	if err != nil {
		s.Log.Warn("scan: a replaced file kept apart", "item", went.id, "error", err)
	}
	return k.path, ok
}
