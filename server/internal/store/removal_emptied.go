package store

import (
	"database/sql"
	"errors"
)

// A show goes with its last episode, and comes back with it.
//
// Taking out the only episode of a show left the show empty, and the next scan dropped it
// for good with its match and its pictures. Restored, the episode belonged to nothing. The
// same went for the last track of an album.

// containers are what a file can be the last of, by the column that names each.
var containers = []struct{ typ, column string }{
	{"Season", "season_id"}, {"Series", "series_id"}, {"MusicAlbum", "parent_id"},
}

// emptiedBy lists the seasons, shows and albums that hold no other file than these.
func (s *Store) emptiedBy(ids []string) ([]string, error) {
	going := map[string]bool{}
	for _, id := range ids {
		going[id] = true
	}
	looked := map[string]bool{}
	var out []string
	for _, c := range containers {
		for _, id := range ids {
			var up string
			err := s.DB.QueryRow(`SELECT u.id FROM item i JOIN item u ON u.id = i.`+c.column+` AND u.type = ? WHERE i.id = ?`,
				c.typ, id).Scan(&up)
			if err != nil && !errors.Is(err, sql.ErrNoRows) {
				return nil, err
			}
			if up == "" || going[up] || looked[up] {
				continue
			}
			looked[up] = true
			under, err := s.Descendants(up)
			if err != nil {
				return nil, err
			}
			others, err := s.filesAmong(under)
			if err != nil {
				return nil, err
			}
			alone := true
			for _, file := range others {
				alone = alone && going[file]
			}
			if !alone {
				continue
			}
			for _, row := range under {
				if !going[row] {
					going[row] = true
					out = append(out, row)
				}
			}
		}
	}
	return out, nil
}

func (s *Store) filesAmong(ids []string) ([]string, error) {
	var files []string
	for _, id := range ids {
		found, err := s.ids(`SELECT id FROM item WHERE id = ? AND is_folder = 0`, id)
		if err != nil {
			return nil, err
		}
		files = append(files, found...)
	}
	return files, nil
}

// withContainers adds the removed season, show or album that these rows sit in, where it is
// not in the library.
func (s *Store) withContainers(batch []removedRow) ([]removedRow, error) {
	in := map[string]bool{}
	for _, r := range batch {
		in[r.id] = true
	}
	for i := 0; i < len(batch); i++ {
		for _, field := range []string{"parent_id", "season_id", "series_id"} {
			up := batch[i].text(field)
			if up == "" || in[up] {
				continue
			}
			in[up] = true
			rows, err := s.removedRows(`WHERE id = ? AND id NOT IN (SELECT id FROM item)`, up)
			if err != nil {
				return nil, err
			}
			batch = append(batch, rows...)
		}
	}
	return batch, nil
}
