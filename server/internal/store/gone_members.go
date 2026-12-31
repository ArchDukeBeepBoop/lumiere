package store

import (
	"database/sql"
	"fmt"
)

// Collections keep their titles through a rename or a merge.
//
// A repair or a scan that re-creates a show under a new id deleted the old row
// and left every collection holding it pointing at nothing: the trial's
// CollectionsWithGoneTitles went from 3 to 4 on 2026-12-04, a series whose
// folder was renamed, back under a new id with the same TMDB match. Four
// passes can delete a title, some silently, so the fix is in the database and
// covers them all: triggers note what a collection member was as it goes —
// its TMDB match too, which a removal deletes first —
// and HealCollectionMembers moves the collection to its successor.
const goneMemberDDL = `
CREATE TABLE IF NOT EXISTS gone_member (
    id         TEXT PRIMARY KEY,
    type       TEXT NOT NULL,
    library_id TEXT,
    name       TEXT,
    tmdb       TEXT,
    gone_at    TEXT NOT NULL
);
CREATE TRIGGER IF NOT EXISTS gone_member_match BEFORE DELETE ON item_value
WHEN OLD.kind = 'provider:Tmdb' AND EXISTS (SELECT 1 FROM link WHERE child_id = OLD.item_id)
BEGIN
    INSERT INTO gone_member (id, type, tmdb, gone_at)
    VALUES (OLD.item_id, '', OLD.value, strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
    ON CONFLICT(id) DO UPDATE SET tmdb = excluded.tmdb;
END;
CREATE TRIGGER IF NOT EXISTS gone_member_note BEFORE DELETE ON item
WHEN OLD.type <> 'BoxSet' AND EXISTS (SELECT 1 FROM link WHERE child_id = OLD.id)
BEGIN
    INSERT INTO gone_member (id, type, library_id, name, tmdb, gone_at)
    VALUES (OLD.id, OLD.type, OLD.library_id, OLD.name,
            (SELECT value FROM item_value WHERE item_id = OLD.id AND kind = 'provider:Tmdb'),
            strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
    ON CONFLICT(id) DO UPDATE SET type = excluded.type, library_id = excluded.library_id,
        name = excluded.name, tmdb = COALESCE(excluded.tmdb, gone_member.tmdb), gone_at = excluded.gone_at;
END;`

func ensureGoneMembers(db *sql.DB) error {
	if _, err := db.Exec(goneMemberDDL); err != nil {
		return fmt.Errorf("gone members: %w", err)
	}
	return nil
}

// HealCollectionMembers moves each collection entry whose title is gone to the
// one title that took its place: same type and library, and the same TMDB
// match or the same name. Exactly one, or nothing is moved — a guess is worse
// than the gap, which Library Health still shows. Returns how many moved.
func HealCollectionMembers(db *sql.DB) (int, error) {
	rows, err := db.Query(`
		SELECT l.parent_id, l.child_id, g.type, COALESCE(g.library_id, ''), COALESCE(g.name, ''), COALESCE(g.tmdb, '')
		FROM link l JOIN gone_member g ON g.id = l.child_id
		WHERE NOT EXISTS (SELECT 1 FROM item i WHERE i.id = l.child_id)`)
	if err != nil {
		return 0, err
	}
	type gap struct{ parent, child, typ, library, name, tmdb string }
	var gaps []gap
	for rows.Next() {
		var g gap
		if rows.Scan(&g.parent, &g.child, &g.typ, &g.library, &g.name, &g.tmdb) == nil {
			gaps = append(gaps, g)
		}
	}
	if err := rows.Err(); err != nil {
		return 0, err
	}
	rows.Close()
	moved := 0
	for _, g := range gaps {
		candidates, err := successors(db, g.typ, g.library, g.name, g.tmdb)
		if err != nil {
			return moved, err
		}
		if len(candidates) != 1 {
			continue
		}
		// Already in the collection under its new id: the entry is left for
		// Library Health rather than deleted. Deleting it is a collection
		// losing a member, which the trial guards against (2300 → 2298 on
		// 2026-12-04), and the person clears it there in one click.
		var present int
		if err := db.QueryRow(`SELECT count(*) FROM link WHERE parent_id = ? AND child_id = ?`, g.parent, candidates[0]).Scan(&present); err != nil {
			return moved, err
		}
		if present > 0 {
			continue
		}
		if _, err := db.Exec(`UPDATE link SET child_id = ? WHERE parent_id = ? AND child_id = ?`, candidates[0], g.parent, g.child); err != nil {
			return moved, err
		}
		moved++
	}
	return moved, nil
}

func successors(db *sql.DB, typ, library, name, tmdb string) ([]string, error) {
	query := `SELECT i.id FROM item i WHERE i.type = ? AND COALESCE(i.library_id, '') = ? AND (
		(? <> '' AND EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = i.id AND v.kind = 'provider:Tmdb' AND v.value = ?))
		OR (? <> '' AND i.name = ?))`
	rows, err := db.Query(query, typ, library, tmdb, tmdb, name, name)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var ids []string
	for rows.Next() {
		var id string
		if rows.Scan(&id) == nil {
			ids = append(ids, id)
		}
	}
	return ids, rows.Err()
}
