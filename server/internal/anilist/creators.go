package anilist

import (
	"context"
	"sort"
	"strings"
)

// Who made a title: AniList's staff credits, for the collection of anime by
// women authors and mangaka.

// Credit is one staff credit on an entry.
type Credit struct {
	Staff  int    `json:"i"`
	Name   string `json:"n"`
	Gender string `json:"g,omitempty"` // "Female", "Male", "Non-binary", or "" when AniList has none
	Role   string `json:"r"`
}

// authorRoles are the credits that name who wrote the work an anime adapts —
// the mangaka, the novelist — or who created it outright. Not character
// design or illustration: a light novel's illustrator is not its author.
var authorRoles = map[string]bool{"original creator": true, "original story": true}

// IsAuthorRole says whether a credit names an author; "Original Creator
// (ch 1-3)" counts as much as the bare role.
func IsAuthorRole(role string) bool {
	base, _, _ := strings.Cut(role, " (")
	return authorRoles[strings.ToLower(strings.TrimSpace(base))]
}

// WomenAuthors are the women credited as an entry's author, by name, once
// each: AniList's own "Female", or a person in alsoWomen — someone AniList
// records no gender for whom Wikidata records as a woman, or a name on the
// list counted by hand (CLAMP, a group). Never guessed from a name.
func WomenAuthors(credits []Credit, alsoWomen map[int]bool) []string {
	seen := map[string]bool{}
	var out []string
	for _, c := range credits {
		name := strings.TrimSpace(c.Name)
		if (c.Gender == "Female" || alsoWomen[c.Staff]) && IsAuthorRole(c.Role) && name != "" && !seen[name] {
			seen[name] = true
			out = append(out, name)
		}
	}
	sort.Strings(out)
	return out
}

// Ungendered are the authors credited here with no gender on AniList, by
// staff id — the ones Wikidata is asked about.
func Ungendered(credits []Credit) map[int]string {
	out := map[int]string{}
	for _, c := range credits {
		if c.Gender == "" && IsAuthorRole(c.Role) && strings.TrimSpace(c.Name) != "" {
			out[c.Staff] = strings.TrimSpace(c.Name)
		}
	}
	return out
}

// ShelfName is the row an entry goes on: its woman author, or the women who
// wrote it together, as one name.
func ShelfName(women []string) string { return strings.Join(women, " & ") }

// Credits reads the staff of entries by id, up to fifty: an entry AniList
// answers with no staff maps to an empty list, one it does not answer is
// absent — not asked is not "nobody".
func (c *Client) Credits(ctx context.Context, ids []int) (map[int][]Credit, error) {
	var data struct {
		Page struct {
			Media []struct {
				ID    int `json:"id"`
				Staff struct {
					Edges []struct {
						Role string `json:"role"`
						Node struct {
							ID     int    `json:"id"`
							Gender string `json:"gender"`
							Name   struct {
								Full string `json:"full"`
							} `json:"name"`
						} `json:"node"`
					} `json:"edges"`
				} `json:"staff"`
			} `json:"media"`
		} `json:"Page"`
	}
	query := `query($ids: [Int]) { Page(perPage: 50) { media(id_in: $ids, type: ANIME) { id
		staff(perPage: 25, sort: RELEVANCE) { edges { role node { id gender name { full } } } } } } }`
	if err := c.post(ctx, query, map[string]any{"ids": ids}, &data); err != nil {
		return nil, err
	}
	out := map[int][]Credit{}
	for _, m := range data.Page.Media {
		credits := []Credit{}
		for _, e := range m.Staff.Edges {
			credits = append(credits, Credit{Staff: e.Node.ID, Name: e.Node.Name.Full, Gender: e.Node.Gender, Role: e.Role})
		}
		out[m.ID] = credits
	}
	return out, nil
}
