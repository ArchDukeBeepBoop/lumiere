package store

import (
	"strings"
	"unicode"
)

// nameMatches are the films and shows whose name or original title holds one
// of the theme's keywords as whole words — "vampire" finds "Vampire Hunter D"
// and "The Vampires' Night", never "Vampirella". A plural
// of the keyword's last word counts. Case and punctuation are
// ignored. Narrowed by LIKE in SQL, decided word by word here.
func (s *Store) nameMatches(t Theme) (out []string, ok bool) {
	var likes []string
	var args []any
	var wanted [][]string
	for _, k := range t.Keywords {
		words := nameWords(k)
		if len(words) == 0 {
			continue
		}
		wanted = append(wanted, words)
		likes = append(likes, `lower(i.name) LIKE ?`, `lower(COALESCE(i.original_title, '')) LIKE ?`)
		pattern := "%" + strings.Join(words, "%") + "%"
		args = append(args, pattern, pattern)
	}
	if len(likes) == 0 {
		return nil, true
	}
	query := `SELECT i.id, i.name, COALESCE(i.original_title, '') FROM item i
		WHERE i.type IN ('Movie','Series') AND (` + strings.Join(likes, " OR ") + `)`
	genre, gargs := genreClause(t.Genres)
	rows, err := s.DB.Query(query+genre, append(args, gargs...)...)
	if err != nil {
		return nil, false
	}
	defer rows.Close()
	for rows.Next() {
		var id, name, original string
		if rows.Scan(&id, &name, &original) != nil {
			return nil, false
		}
		for _, w := range wanted {
			if NameHolds(name, w) || NameHolds(original, w) {
				out = append(out, id)
				break
			}
		}
	}
	return out, rows.Err() == nil
}

// nameWords is a name in lower case, cut into words at anything that is not a
// letter or digit.
func nameWords(name string) []string {
	return strings.FieldsFunc(strings.ToLower(name), func(r rune) bool {
		return !unicode.IsLetter(r) && !unicode.IsNumber(r)
	})
}

// NameHolds reports whether a name holds these words in a row, the last one
// allowed a plural ending.
func NameHolds(name string, words []string) bool {
	have := nameWords(name)
	for i := 0; i+len(words) <= len(have); i++ {
		matched := true
		for j, w := range words {
			h := have[i+j]
			if h == w {
				continue
			}
			if j == len(words)-1 && (h == w+"s" || h == w+"es") {
				continue
			}
			matched = false
			break
		}
		if matched {
			return true
		}
	}
	return false
}

// inPremiereOrder drops repeats and orders titles by release, then name.
func (s *Store) inPremiereOrder(ids []string) ([]string, bool) {
	if len(ids) == 0 {
		return nil, true
	}
	seen := map[string]bool{}
	var marks []string
	var args []any
	for _, id := range ids {
		if seen[id] {
			continue
		}
		seen[id] = true
		marks = append(marks, "?")
		args = append(args, id)
	}
	return s.idRead(`SELECT id FROM item WHERE id IN (`+strings.Join(marks, ",")+`)
		ORDER BY COALESCE(premiere_date, ''), name`, args...)
}
