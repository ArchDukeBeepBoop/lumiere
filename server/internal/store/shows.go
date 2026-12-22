package store

import (
	"fmt"
	"path/filepath"
	"strings"
)

// NextUp answers "what do I watch next in each series I have started".
//
// Jellyfin's rule, reproduced: for every series with at least one played
// episode, the lowest-numbered unwatched episode that comes after the furthest
// point reached. Series nobody has begun are excluded — that is what a Latest
// shelf is for, and folding them in turns Next Up into a list of things never
// started.
//
// "After the furthest point reached" rather than "the first unwatched" matters
// on any series watched out of order or with a gap: skipping one episode in the
// middle of season 1 should not park Next Up on it forever while the viewer is
// three seasons ahead.
const nextUpQuery = `
-- Driven from what has been watched (about a thousand rows), not from every
-- episode in the library (forty-four thousand): the first form scanned them
-- all and then re-checked each candidate against its whole show, and took up
-- to sixteen seconds on a busy server — past the app's four-second wait, so
-- Up Next kept showing what it had last time. Same answer, a quarter of the
-- work; nextUpReferenceQuery in the tests keeps the original to compare.
WITH watched AS (
    SELECT e.series_id,
           MAX(COALESCE(e.parent_index_number, 0) * 100000
               + COALESCE(e.index_number, 0)) AS furthest,
           MAX(u.last_played) AS last_played
    FROM user_data u
    CROSS JOIN item e ON e.id = u.item_id
    WHERE u.played = 1
      AND e.type = 'Episode' AND e.series_id IS NOT NULL
      AND COALESCE(e.parent_index_number, 1) <> 0
    GROUP BY e.series_id
),
-- Every unplayed episode past the furthest watched one, in a watched show.
-- Specials count as blockers, as they did, but are never offered.
pending AS (
    SELECT w.series_id, w.last_played, i.id,
           COALESCE(i.parent_index_number, 0) * 100000
               + COALESCE(i.index_number, 0) AS pos,
           COALESCE(i.parent_index_number, 1) <> 0 AS eligible
    FROM watched w
    CROSS JOIN item i ON i.series_id = w.series_id
    LEFT JOIN user_data u ON u.item_id = i.id
    WHERE i.type = 'Episode'
      AND i.extra_type IS NULL
      AND COALESCE(u.played, 0) = 0
      AND COALESCE(i.parent_index_number, 0) * 100000
          + COALESCE(i.index_number, 0) > w.furthest
),
firsts AS (
    SELECT series_id, MIN(pos) AS pos FROM pending GROUP BY series_id
)
SELECT %s FROM pending p
JOIN firsts f ON f.series_id = p.series_id AND f.pos = p.pos
JOIN item i ON i.id = p.id
WHERE p.eligible
  %s
ORDER BY p.last_played DESC
LIMIT ?`

func (s *Store) NextUp(seriesID string, limit int) ([]Item, error) {
	if limit <= 0 {
		limit = 20
	}
	// The home screen asks on every rebuild; the answer changes only when
	// watch state or the episode list does. See nextUpCache.
	fingerprint := s.nextUpFingerprint()
	key := fmt.Sprintf("%p|%s|%d|%s", s.DB, seriesID, limit, fingerprint)
	if fingerprint != "" {
		if items, ok := nextUpCache.get(key); ok {
			return items, nil
		}
	}
	items, err := s.nextUpQuery(seriesID, limit)
	if err == nil && fingerprint != "" {
		nextUpCache.put(key, items)
	}
	return items, err
}

func (s *Store) nextUpQuery(seriesID string, limit int) ([]Item, error) {
	filter := ""
	var args []any
	if seriesID != "" {
		filter = "AND i.series_id = ?"
		args = append(args, seriesID)
	}
	args = append(args, limit)

	return s.queryItems(fmt.Sprintf(nextUpQuery, itemColumns, filter), args...)
}

// Similar ranks by what a title is about, not only what shelf it is on.
//
// It scored by shared genres alone, so a monster film's "related" was any
// horror film (2026-11-29). Now, summed per candidate:
//   - shared movie-database keywords ("kaiju", "nuclear test", "man vs nature"),
//     each weighted by rarity: one no other title has counts ~3, one a
//     thousand titles share counts almost nothing;
//   - shared director or writer, 3 each: the same hands tend to tell the same
//     kind of story;
//   - shared genres, 1 each, which still orders titles with no keywords;
//   - shared studio, 0.5.
//
// Same type and library as before, the item itself and extras excluded.
const similarQuery = `
WITH src AS (SELECT ? AS id),
tags AS (
	SELECT v.value, COUNT(*) AS n FROM item_value v
	WHERE v.kind = 'tag' AND v.value IN (SELECT value FROM item_value WHERE item_id = (SELECT id FROM src) AND kind = 'tag')
	GROUP BY v.value),
scores AS (
	SELECT v.item_id AS id, SUM(12.0 / (t.n + 3)) AS s FROM item_value v JOIN tags t ON t.value = v.value
	WHERE v.kind = 'tag' GROUP BY v.item_id
	UNION ALL
	SELECT p.item_id, 3.0 * COUNT(DISTINCT p.person_id) FROM person p
	WHERE p.type IN ('Director', 'Writer') AND p.person_id IN (
		SELECT person_id FROM person WHERE item_id = (SELECT id FROM src) AND type IN ('Director', 'Writer'))
	GROUP BY p.item_id
	UNION ALL
	SELECT item_id, 1.0 * COUNT(*) FROM item_value WHERE kind = 'genre' AND value IN (
		SELECT value FROM item_value WHERE item_id = (SELECT id FROM src) AND kind = 'genre')
	GROUP BY item_id
	UNION ALL
	SELECT item_id, 0.5 * COUNT(*) FROM item_value WHERE kind = 'studio' AND value IN (
		SELECT value FROM item_value WHERE item_id = (SELECT id FROM src) AND kind = 'studio')
	GROUP BY item_id),
ranked AS (SELECT id, SUM(s) AS score FROM scores GROUP BY id)
SELECT %s FROM item i JOIN ranked r ON r.id = i.id
WHERE i.id <> (SELECT id FROM src)
  AND i.type = (SELECT type FROM item WHERE id = (SELECT id FROM src))
  AND (i.library_id = (SELECT library_id FROM item WHERE id = (SELECT id FROM src))
       OR (SELECT library_id FROM item WHERE id = (SELECT id FROM src)) IS NULL)
  AND i.extra_type IS NULL
ORDER BY r.score DESC, i.community_rating DESC, i.sort_name COLLATE NOCASE
LIMIT ?`

func (s *Store) Similar(itemID string, limit int) ([]Item, error) {
	if limit <= 0 {
		limit = 12
	}
	return s.queryItems(fmt.Sprintf(similarQuery, itemColumns),
		itemID, limit)
}

// Extras are the bonus features attached to an item: anything filed under it
// that carries an ExtraType, which is exactly what the list endpoints exclude.
// Extras are found by where they are, not only by what they are filed under.
//
// Only direct children counted, and almost none are: of 1,006 extras here, 760
// name no parent at all, 180 sit under a season and 66 under a folder the scan
// made for the show's directory — ACCA 13's Extras folder among them, so its
// openings, endings and specials never reached its page. An extra inside a
// show's own folder is that show's, at any depth. A film's are the ones in an
// extras folder beside its file, and only where that folder holds one film —
// a directory of fifty films does not share its extras between them.
const extrasQuery = `
SELECT %s FROM item i
WHERE i.extra_type IS NOT NULL AND (
	i.parent_id = ?
	OR (? <> '' AND i.path LIKE ? ESCAPE '\'))
ORDER BY i.extra_type, i.sort_name COLLATE NOCASE, i.id`

func (s *Store) Extras(itemID string) ([]Item, error) {
	prefix := s.extrasFolder(itemID)
	pattern := ""
	if prefix != "" {
		pattern = likeEscape(prefix) + "/%"
	}
	return s.queryItems(fmt.Sprintf(extrasQuery, itemColumns), itemID, prefix, pattern)
}

// extrasFolder is where an item's extras live: a show's own folder, or a
// film's folder when it is that film's alone. "" when there is no telling.
func (s *Store) extrasFolder(itemID string) string {
	var kind, path string
	s.DB.QueryRow(`SELECT type, COALESCE(path, '') FROM item WHERE id = ?`, itemID).Scan(&kind, &path)
	switch {
	case path == "":
		return ""
	case kind == "Series":
		return path
	case kind == "Movie":
		dir := filepath.Dir(path)
		var films int
		s.DB.QueryRow(`SELECT count(*) FROM item WHERE type = 'Movie' AND extra_type IS NULL
			AND path LIKE ? ESCAPE '\' AND path NOT LIKE ? ESCAPE '\'`,
			likeEscape(dir)+"/%", likeEscape(dir)+"/%/%").Scan(&films)
		if films == 1 {
			return dir
		}
	}
	return ""
}

// likeEscape makes a path safe inside a LIKE pattern.
func likeEscape(p string) string {
	return strings.NewReplacer(`\`, `\\`, "%", `\%`, "_", `\_`).Replace(p)
}

// queryItems runs a hand-written query that shares the standard projection and
// hydrates the result the same way a list does — so an episode from Next Up
// carries the same artwork and watch state as the same episode from /Items.
func (s *Store) queryItems(query string, args ...any) ([]Item, error) {
	rows, err := s.DB.Query(query, args...)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	var out []Item
	for rows.Next() {
		it, err := scanItem(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, it)
	}
	if err := rows.Err(); err != nil {
		return nil, err
	}
	return out, s.hydrate(out)
}
