package store

// A library made private takes what was made of its titles with it. A collection's name and
// its made-up picture both say what is in it, and the passes that fill collections only add
// to them: nothing else would ever take such a title out again.

// container is a collection or a playlist, and what is known of it.
type container struct {
	id, kind, folder        string
	marked, automatic, made bool // of the private room; filled by this server; its picture too
}

func (s *Store) containers() ([]container, error) {
	rows, err := s.DB.Query(`SELECT b.id, b.type, COALESCE(b.library_id, ''),
		EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = b.id AND v.kind = 'room:private'),
		EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = b.id AND v.kind IN
			('auto:collection', 'theme', 'anilist:franchise', 'women_creators', 'smart:rules')),
		EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = b.id AND v.kind = 'art:mosaic')
		FROM item b WHERE b.type IN ('BoxSet', 'Playlist') ORDER BY b.id`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []container
	for rows.Next() {
		var c container
		if err := rows.Scan(&c.id, &c.kind, &c.folder, &c.marked, &c.automatic, &c.made); err != nil {
			return nil, err
		}
		out = append(out, c)
	}
	return out, rows.Err()
}

// KeepRoomsApart puts every collection and playlist in the room its titles are from. The main
// room's automatic ones lose their private titles. One with no other titles moves to the
// private room, and one whose library is private no longer comes back. One made by hand of
// both kinds stays, and the apps hide what is private in it. It answers the ones whose
// made-up picture has to be made again.
func (s *Store) KeepRoomsApart() (redraw []string, err error) {
	rooms, err := s.LibraryRooms()
	if err != nil {
		return nil, err
	}
	all, err := s.containers()
	if err != nil {
		return nil, err
	}
	for _, c := range all {
		if rooms.In(c.folder, true) {
			continue
		}
		members, err := s.linkedMembers(c.id)
		if err != nil {
			return redraw, err
		}
		in, err := s.LibrariesOf(members)
		if err != nil {
			return redraw, err
		}
		home, private := "", []string{}
		for _, m := range members {
			if folder, there := in[m]; there && rooms.In(folder, true) {
				private = append(private, m)
				if _, known := rooms.Room(folder); known && home == "" {
					home = folder
				}
			}
		}
		if folders := rooms.PrivateFolders(); len(private) > 0 && home == "" && len(folders) > 0 {
			home = folders[0]
		}
		switch {
		case c.marked || (len(private) == len(in) && home != ""):
			err = s.refile(c, home, rooms)
		case len(private) == 0:
		default:
			if c.automatic {
				err = s.RemoveLinks(c.id, private)
			}
			if c.made {
				redraw = append(redraw, c.id)
			}
		}
		if err != nil {
			return redraw, err
		}
	}
	return redraw, nil
}

// refile moves a collection or playlist to a private library's folder, or to the main room
// for "". An automatic one joins the one its new room has for the same thing.
func (s *Store) refile(c container, folder string, rooms LibraryRooms) error {
	if c.automatic {
		where, args := rooms.Clause("b.library_id", folder != "")
		twin, err := s.first(`SELECT b.id FROM item b JOIN item_value v ON v.item_id = b.id
			JOIN item_value o ON o.item_id = ? AND o.kind = v.kind
			WHERE b.id <> o.item_id AND b.type = 'BoxSet' AND (
				(v.kind IN ('theme', 'tmdb_collection') AND v.value = o.value) OR
				(v.kind IN ('anilist:franchise', 'women_creators') AND
				 replace(replace(v.value, 'library', ''), 'room', '') = replace(replace(o.value, 'library', ''), 'room', '')))
			AND `+where+` LIMIT 1`, append([]any{c.id}, args...)...)
		if err != nil {
			return err
		}
		if twin != "" {
			_, err = s.MergeCollection(c.id, twin)
			return err
		}
	}
	tx, err := s.DB.Begin()
	if err != nil {
		return err
	}
	defer tx.Rollback()
	parent, library, mark, from, to := folder, folder, "1", "library", "room"
	if folder == "" {
		mark, from, to = "", to, from
		if c.kind == "BoxSet" {
			parent, library = s.collectionsHome(tx)
		}
	}
	if err := SetValue(tx, c.id, "room:private", mark); err != nil {
		return err
	}
	if _, err := tx.Exec(`UPDATE item SET parent_id = NULLIF(?, ''), library_id = NULLIF(?, '') WHERE id = ?`, parent, library, c.id); err != nil {
		return err
	}
	// The pass that fills it looks for the room's own.
	if _, err := tx.Exec(`UPDATE item_value SET value = replace(value, ?, ?)
		WHERE item_id = ? AND kind IN ('anilist:franchise', 'women_creators')`, from, to, c.id); err != nil {
		return err
	}
	return tx.Commit()
}

// DropMadePoster takes away a made-up picture with no title left to make it from.
func (s *Store) DropMadePoster(id string) error {
	if _, err := s.DB.Exec(`DELETE FROM image WHERE item_id = ? AND kind = 'Primary'
		AND EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = image.item_id AND v.kind = 'art:mosaic')`, id); err != nil {
		return err
	}
	return s.SetItemValue(id, "art:mosaic", "")
}
