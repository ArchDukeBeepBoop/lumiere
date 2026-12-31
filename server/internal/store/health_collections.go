package store

import (
	"sort"
	"strings"
)

// duplicateCollections finds collections that repeat another: the same name
// once "Collection" is dropped, or every member already inside a larger one.
// Each sample's parts are the collections it repeats, so the card can offer
// to merge it into one of them.
func (s *Store) duplicateCollections() (HealthIssue, error) {
	issue := HealthIssue{Kind: "DuplicateCollections", Samples: []HealthSample{}}
	// Compared in memory, not in one SQL join of every collection with every
	// other: that ran nested link lookups for each of sixty thousand pairs,
	// and the report runs after every sync.
	type box struct {
		id, name, key string
		private       bool
		members       map[string]bool
	}
	rooms, err := s.LibraryRooms()
	if err != nil {
		return issue, err
	}
	rows, err := s.DB.Query(`SELECT id, name, COALESCE(library_id, '') FROM item WHERE type = 'BoxSet'`)
	if err != nil {
		return issue, err
	}
	defer rows.Close()
	// Compared in its own room only: the other room's names are not given.
	var boxes []*box
	byID := map[string]*box{}
	for rows.Next() {
		b := &box{members: map[string]bool{}}
		var folder string
		if err := rows.Scan(&b.id, &b.name, &folder); err != nil {
			return issue, err
		}
		b.key = strings.ToLower(strings.TrimSpace(strings.ReplaceAll(b.name, "Collection", "")))
		b.private = rooms.In(folder, true)
		boxes = append(boxes, b)
		byID[b.id] = b
	}
	if err := rows.Err(); err != nil {
		return issue, err
	}
	rows.Close()
	links, err := s.DB.Query(`SELECT l.parent_id, l.child_id FROM link l JOIN item b ON b.id = l.parent_id AND b.type = 'BoxSet'`)
	if err != nil {
		return issue, err
	}
	defer links.Close()
	for links.Next() {
		var parent, child string
		if err := links.Scan(&parent, &child); err != nil {
			return issue, err
		}
		if b := byID[parent]; b != nil {
			b.members[child] = true
		}
	}
	if err := links.Err(); err != nil {
		return issue, err
	}
	links.Close()
	sort.Slice(boxes, func(i, j int) bool { return boxes[i].name < boxes[j].name })
	for _, item := range boxes {
		var parts []HealthPart
		for _, d := range boxes {
			if d.id == item.id || d.private != item.private {
				continue
			}
			sameName := d.key == item.key && item.id > d.id
			within := len(item.members) > 0 && len(item.members) < len(d.members)
			if within {
				for m := range item.members {
					if !d.members[m] {
						within = false
						break
					}
				}
			}
			if sameName || within {
				parts = append(parts, HealthPart{ID: d.id, Name: d.name})
			}
		}
		if len(parts) == 0 {
			continue
		}
		issue.Samples = append(issue.Samples, HealthSample{ID: item.id, Name: item.name, Parts: parts})
	}
	return issue, nil
}
