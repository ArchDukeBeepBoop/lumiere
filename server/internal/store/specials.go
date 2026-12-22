package store

import (
	"path/filepath"
	"regexp"
	"strconv"
)

// A file that names itself a special, wherever it sits.
//
// Specials are often kept in the season folder they aired beside:
// `Bookworm/Season 2/Bookworm - Special 1 - Side Story.mkv`. The season-folder
// rule read the first number in the name as the episode, so that file became
// season 2 episode 1 — beside the real episode 1, with both sharing a number and
// the list out of order. Sixty-one such files in forty-six shows here.
//
// Three shapes, each anchored so a title that merely contains the word does not
// match: ` - Special 3 - ` (or at the end), `SP01` / `SP01E02`, and `OVA 2`.
var specialPatterns = []*regexp.Regexp{
	regexp.MustCompile(`(?i)(?:^|\s)-\s*special\s*(\d{1,3})(?:\s*-|\s*$)`),
	regexp.MustCompile(`(?i)(?:^|[\s._\[-])sp(\d{1,3})(?:e(\d{1,3}))?(?:$|[\s._\]-])`),
	regexp.MustCompile(`(?i)(?:^|[\s._\[-])(?:ova|oad)[\s._-]*(\d{1,3})(?:$|[\s._\]-])`),
}

// ParseSpecial is the special's number, from a filename that names one. A
// filename that also states a season and an episode (`S02E05`) is not read
// here: that numbering wins, as everywhere else.
func ParseSpecial(path string) (int, bool) {
	if _, _, ok := ParseEpisodeNumbering(path); ok {
		return 0, false
	}
	name := filepath.Base(path)
	name = name[:len(name)-len(filepath.Ext(name))]
	for _, pattern := range specialPatterns {
		match := pattern.FindStringSubmatch(name)
		if match == nil {
			continue
		}
		// `SP01E02`: the second number is the episode within the specials.
		digits := match[1]
		if len(match) > 2 && match[2] != "" {
			digits = match[2]
		}
		if n, err := strconv.Atoi(digits); err == nil && n > 0 {
			return n, true
		}
	}
	return 0, false
}
