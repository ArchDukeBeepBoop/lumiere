package store

import (
	"regexp"
	"strings"
)

// Episodes TMDB could not name, named from their own files.
//
// The naming pass matches an episode to TMDB's listing by season and episode
// number, and some shows are split differently there than on disk — Justice
// League's third season is Justice League Unlimited on TMDB, Gintama's
// seasons follow a different count. Those episodes kept the scanner's
// `Show - 3x03 - Kid Stuff`, when the title was sitting in the filename all
// along. Only once TMDB has been asked and had nothing: a title from the
// provider is the better one, and this is the fallback, never the first try.

// filenameTitle reads the title after a season-and-episode marker:
// `Show - 3x03 - Kid Stuff` and `Show - S02E17 - Lake Laogai` give the part
// after the marker. Pure, so it can be tested against real names.
// Specials name themselves too: `Show - Special 1 - Side Story`, `Show - SP03 -
// Clips`. See ParseSpecial.
var filenameTitle = regexp.MustCompile(`(?i)(?:\b\d{1,2}x\d{1,4}|\bS\d{1,2}E\d{1,4}|-\s*special\s*\d{1,3}|\bSP\d{1,3}(?:E\d{1,3})?)\s*-\s*(.+)$`)

// dashedTitles read the title after the dashed numbering of episodePatterns.
var dashedTitles = []*regexp.Regexp{
	regexp.MustCompile(`(?i)\s-\s+season\s\d{1,2}\s-\s+episode\s\d{1,3}[\s.–-]+(.+)$`),
	regexp.MustCompile(`(?i)\s-\s+season\s\d{1,2}\s-\s+\d{1,3}\s+[-–]\s+(.+)$`),
	regexp.MustCompile(`\s-\s\d{1,2}\s-\s\d{1,3}\s+[-–]\s+(.+)$`),
}

// TitleFromFilename is the episode title a filename carries, if any.
func TitleFromFilename(name string) (string, bool) {
	match := filenameTitle.FindStringSubmatch(name)
	for i := 0; match == nil && i < len(dashedTitles); i++ {
		match = dashedTitles[i].FindStringSubmatch(name)
	}
	if match == nil {
		return "", false
	}
	title := strings.TrimSpace(match[1])
	// A bare number or a release tag is not a title.
	if title == "" || strings.Trim(title, "0123456789 ") == "" {
		return "", false
	}
	return title, true
}

// TitleUnmatchedEpisodes renames every episode TMDB has answered for — or had
// nothing for — that still wears its filename, to the title in that filename.
// Locked names are left alone. Returns how many were renamed.
func (s *Store) TitleUnmatchedEpisodes() (int, error) {
	rows, err := s.DB.Query(`
		SELECT id, name FROM item i
		WHERE type = 'Episode'
		  AND EXISTS (SELECT 1 FROM item_value v WHERE v.item_id = i.id
		              AND v.kind IN ('provider:none', 'episode:enriched'))
		  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = i.id
		                  AND l.kind IN ('lock:name', 'lock:*'))`)
	if err != nil {
		return 0, err
	}
	type rename struct{ id, title string }
	var renames []rename
	for rows.Next() {
		var id, name string
		if err := rows.Scan(&id, &name); err != nil {
			rows.Close()
			return 0, err
		}
		if !looksUnnamed(name) {
			continue
		}
		if title, ok := TitleFromFilename(name); ok {
			renames = append(renames, rename{id, title})
		}
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return 0, err
	}
	for _, r := range renames {
		if _, err := s.DB.Exec(`UPDATE item SET name = ?, sort_name = ? WHERE id = ?`,
			r.title, r.title, r.id); err != nil {
			return 0, err
		}
	}
	return len(renames), nil
}

// TitleAllFromFilenames is the Library Health fix for "Episodes named after
// their file": every such episode takes the title its filename carries,
// whether or not the naming pass ever reached it. Some never will — a show
// matched to the wrong entry ("Dark Matter" for files that say "Dark") or
// split differently on the movie database. The name it had is kept beside it,
// so UndoFileTitles puts every one back. Locked names are left alone.
func (s *Store) TitleAllFromFilenames() (int, error) {
	rows, err := s.DB.Query(`
		SELECT id, name FROM item i
		WHERE type = 'Episode' AND extra_type IS NULL
		  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = i.id
		                  AND l.kind IN ('lock:name', 'lock:*'))`)
	if err != nil {
		return 0, err
	}
	type rename struct{ id, old, title string }
	var renames []rename
	for rows.Next() {
		var id, name string
		if rows.Scan(&id, &name) != nil || !looksUnnamed(name) {
			continue
		}
		if title, ok := TitleFromFilename(name); ok {
			renames = append(renames, rename{id, name, title})
		}
	}
	if err := rows.Err(); err != nil {
		return 0, err
	}
	rows.Close()
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	for _, r := range renames {
		if err := SetValue(tx, r.id, "name:before-file-title", r.old); err != nil {
			return 0, err
		}
		if _, err := tx.Exec(`UPDATE item SET name = ?, sort_name = ? WHERE id = ?`, r.title, r.title, r.id); err != nil {
			return 0, err
		}
	}
	return len(renames), tx.Commit()
}

// UndoFileTitles restores every name TitleAllFromFilenames replaced, but one locked since.
// Of two names kept, the last one replaced is meant.
func (s *Store) UndoFileTitles() (int, error) {
	tx, err := s.DB.Begin()
	if err != nil {
		return 0, err
	}
	defer tx.Rollback()
	res, err := tx.Exec(`
		UPDATE item SET name = v.value, sort_name = v.value
		FROM (SELECT item_id, value, max(rowid) FROM item_value WHERE kind = 'name:before-file-title' GROUP BY item_id) v
		WHERE item.id = v.item_id
		  AND NOT EXISTS (SELECT 1 FROM item_value l WHERE l.item_id = item.id AND l.kind IN ('lock:name', 'lock:*'))`)
	if err != nil {
		return 0, err
	}
	n, _ := res.RowsAffected()
	if _, err := tx.Exec(`DELETE FROM item_value WHERE kind = 'name:before-file-title'`); err != nil {
		return 0, err
	}
	return int(n), tx.Commit()
}

// TitlesAgree is whether a provider's title and a filename's name the same
// episode.
//
// The naming pass matches by number, and where a provider counts seasons
// differently from the folders its numbers point at a different episode:
// Ascendance of a Bookworm's second season took its titles from the fourth.
// Wording varies honestly between a release and a database — "Life
// Improvement and My Stone Slate" against "Life Improvements and Slates" — so
// this compares words, not strings: half the shorter title's words, plurals
// folded and small words dropped, must appear in the other.
func TitlesAgree(a, b string) bool {
	wa, wb := titleWords(a), titleWords(b)
	if len(wa) == 0 || len(wb) == 0 {
		return true // nothing to judge by: not evidence of a mismatch
	}
	shorter, longer := wa, wb
	if len(wb) < len(wa) {
		shorter, longer = wb, wa
	}
	shared := 0
	for w := range shorter {
		if longer[w] {
			shared++
		}
	}
	return shared*2 >= len(shorter)
}

var titleWord = regexp.MustCompile(`[\p{L}\p{N}]+`)

var smallWords = map[string]bool{"a": true, "an": true, "the": true, "and": true,
	"of": true, "to": true, "in": true, "on": true, "my": true, "is": true, "for": true}

func titleWords(title string) map[string]bool {
	words := map[string]bool{}
	for _, w := range titleWord.FindAllString(strings.ToLower(title), -1) {
		if smallWords[w] {
			continue
		}
		if len(w) > 3 && strings.HasSuffix(w, "s") {
			w = strings.TrimSuffix(w, "s")
		}
		words[w] = true
	}
	return words
}

// TitleVerdict is what a provider's title says about the episode it was
// matched to.
type TitleVerdict int

const (
	// TitleMatches: the provider is describing this episode, or a translation
	// of it — use everything it says.
	TitleMatches TitleVerdict = iota
	// TitleShifted: the provider's title is another file's in the same show.
	// Its numbering is offset from the folders', so it is describing a
	// different episode: the file's title stands, and the synopsis and still
	// are not this episode's.
	TitleShifted
	// TitleGeneric: "Episode 4" — a placeholder, worse than the file's own
	// title, though its synopsis may still be right.
	TitleGeneric
)

var genericTitle = regexp.MustCompile(`(?i)^\s*(episode|ep\.?|chapter)\s*\d+\s*$`)

// JudgeProviderTitle decides between those, from the provider's title, this
// file's own title, and the titles the show's other files carry.
//
// Matching another file is the only evidence of a shift that is not also what
// an honest translation looks like: "Destinies Converge" against "The
// Inevitable Encounter" matches no other file, and its synopsis is right.
func JudgeProviderTitle(provider, own string, others []string) TitleVerdict {
	if genericTitle.MatchString(provider) && !genericTitle.MatchString(own) && own != "" {
		return TitleGeneric
	}
	if own == "" || TitlesAgree(provider, own) {
		return TitleMatches
	}
	for _, other := range others {
		if other != own && titlesMatchClosely(provider, other) {
			return TitleShifted
		}
	}
	return TitleMatches
}

// titlesMatchClosely holds two titles to the longer one's words, not the
// shorter's: one shared word between "Meeting" and "Meeting Again" is not
// enough to call an episode shifted.
func titlesMatchClosely(a, b string) bool {
	wa, wb := titleWords(a), titleWords(b)
	if len(wa) == 0 || len(wb) == 0 {
		return false
	}
	longer, shorter := wa, wb
	if len(wb) > len(wa) {
		longer, shorter = wb, wa
	}
	shared := 0
	for w := range shorter {
		if longer[w] {
			shared++
		}
	}
	return shared*2 >= len(longer)
}
