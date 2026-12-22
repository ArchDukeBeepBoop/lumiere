package store

import (
	"encoding/json"
	"strings"
)

// Theme collections: films and shows gathered by what they are about —
// immortality, time loops, cop dramas — from the movie database's keywords,
// which the library already carries as tags. A theme matches a title that has
// any of its keywords, and, where it names genres, one of those too.
type Theme struct {
	Slug     string   `json:"Slug"`
	Name     string   `json:"Name"`
	Keywords []string `json:"Keywords"`
	Genres   []string `json:"Genres"`
	Enabled  bool     `json:"Enabled"`
	Custom   bool     `json:"Custom"`
	// MatchNames also finds titles whose name or original title holds one of
	// the keywords as whole words, for libraries the movie database has no
	// keywords for — the private room's, mostly.
	MatchNames bool `json:"MatchNames"`
	// Rule names a built-in that finds its titles by a ranking rather than
	// keywords — "binge", "openings" (themes_rules.go) — in ranked order, kept
	// to Limit after the room's filter. Never set on a theme someone adds.
	Rule  string `json:"Rule,omitempty"`
	Limit int    `json:"Limit,omitempty"`
}

// DefaultThemes are the themes Lumiere comes with, all on.
var DefaultThemes = []Theme{
	{Slug: "immortality", Name: "Immortality", Keywords: []string{"immortality", "immortal", "eternal life", "elixir of life", "fountain of youth", "eternal youth"}},
	{Slug: "time-loops", Name: "Time Loops", Keywords: []string{"time loop", "groundhog day", "repeating day", "stuck in time"}},
	{Slug: "time-travel", Name: "Time Travel", Keywords: []string{"time travel", "time machine", "time paradox"}},
	{Slug: "cop-dramas", Name: "Cop Dramas", Keywords: []string{"police procedural", "police", "police officer", "police detective", "cop", "detective", "homicide detective"}, Genres: []string{"Crime"}},
	{Slug: "heists", Name: "Heists", Keywords: []string{"heist", "bank robbery", "robbery", "con artist", "thief"}},
	{Slug: "courtroom", Name: "Courtroom", Keywords: []string{"courtroom", "trial", "lawyer", "legal drama", "attorney"}},
	{Slug: "serial-killers", Name: "Serial Killers", Keywords: []string{"serial killer", "murder investigation"}},
	{Slug: "post-apocalypse", Name: "After the End", Keywords: []string{"post-apocalyptic future", "post-apocalyptic", "apocalypse", "end of the world"}},
	{Slug: "dystopia", Name: "Dystopias", Keywords: []string{"dystopia", "totalitarianism", "authoritarian regime"}},
	{Slug: "artificial-intelligence", Name: "Thinking Machines", Keywords: []string{"artificial intelligence (a.i.)", "artificial intelligence", "android", "robot", "cyborg"}},
	{Slug: "zombies", Name: "Zombies", Keywords: []string{"zombie", "zombie apocalypse", "undead"}},
	{Slug: "vampires", Name: "Vampires", Keywords: []string{"vampire"}},
	{Slug: "revenge", Name: "Revenge", Keywords: []string{"revenge", "vengeance"}},
	{Slug: "survival", Name: "Survival", Keywords: []string{"survival", "stranded", "deserted island"}},
	{Slug: "body-swap", Name: "Body Swaps", Keywords: []string{"body swap", "switching bodies"}},
	{Slug: "isekai", Name: "Another World", Keywords: []string{"isekai", "transported to another world", "reincarnation"}},
	{Slug: "space", Name: "Lost in Space", Keywords: []string{"space travel", "spaceship", "outer space", "space opera"}},
	{Slug: "superheroes", Name: "Superheroes", Keywords: []string{"superhero"}},
	{Slug: "martial-arts", Name: "Martial Arts", Keywords: []string{"martial arts", "kung fu"}},
	{Slug: "mcu", Name: "Marvel Cinematic Universe", Keywords: []string{"marvel cinematic universe (mcu)"}},
	{Slug: "dc", Name: "DC Universe", Keywords: []string{"dc extended universe (dceu)", "dc universe (dcu)", "dc animated movie universe", "dc comics"}},
	{Slug: "shared-universes", Name: "Cinematic Universes", Keywords: []string{"shared universe", "cinematic universe", "monsterverse", "the conjuring universe", "dark universe", "wizarding world"}},
	{Slug: "haunted", Name: "Haunted", Keywords: []string{"haunted house", "ghost", "haunting"}},
	// Special collections (2026-12-21). Winter is anime only, and takes the
	// cosy (iyashikei) beside the snow: holiday anime alone are a handful.
	{Slug: "winter-holidays", Name: "Anime for the Winter Holidays", Genres: []string{"Animation"},
		Keywords: []string{"christmas", "christmas eve", "christmas party", "santa claus", "winter", "snow",
			"snowy mountains", "new year's eve", "new year", "holiday", "family holiday", "iyashikei"}},
	{Slug: "bingeable", Name: "Binge-Worthy", Rule: RuleBinge, Limit: 100},
	{Slug: "top-openings", Name: "Top 100 Anime Openings", Rule: RuleOpenings, Limit: 100},
}

const metaThemes = "theme_collections"

// Each room keeps its own list (2026-12-20). The private room's key; until it
// is first saved, the private room reads the shared list it used to follow.
const metaThemesPrivate = "theme_collections_private"

func themesKey(private bool) string {
	if private {
		return metaThemesPrivate
	}
	return metaThemes
}

// Themes is the main room's list.
func (s *Store) Themes() []Theme {
	themes, _ := s.ThemesFor(false)
	return themes
}

// ThemesFor is one room's list: the built-in themes with that room's switches
// over them, then the themes added in that room. ok is false when the saved
// list could not be read — the defaults then stand in, and nothing may be
// removed on their word: no answer is not "no themes".
func (s *Store) ThemesFor(private bool) (themes []Theme, ok bool) {
	raw, err := s.Meta(themesKey(private))
	if err == nil && raw == "" && private {
		raw, err = s.Meta(metaThemes)
	}
	var saved []Theme
	if err == nil && raw != "" {
		err = json.Unmarshal([]byte(raw), &saved)
	}
	bySlug := map[string]Theme{}
	for _, t := range saved {
		bySlug[t.Slug] = t
	}
	var out []Theme
	for _, t := range DefaultThemes {
		t.Enabled = true
		// Only the switch is the owner's: a save sends every theme back
		// whole, and keeping its keywords froze each built-in theme at the
		// day it was saved, so improving one never reached anyone.
		if own, ok := bySlug[t.Slug]; ok {
			t.Enabled = own.Enabled
			t.MatchNames = own.MatchNames
		}
		out = append(out, t)
	}
	for _, t := range saved {
		if t.Custom {
			t.Rule, t.Limit = "", 0 // rules are built-in only
			out = append(out, t)
		}
	}
	return out, err == nil
}

// SaveThemes keeps the main room's list as given.
func (s *Store) SaveThemes(themes []Theme) error { return s.SaveThemesFor(false, themes) }

// SaveThemesFor keeps one room's list as given.
func (s *Store) SaveThemesFor(private bool, themes []Theme) error {
	data, err := json.Marshal(themes)
	if err != nil {
		return err
	}
	return s.SetMeta(themesKey(private), string(data))
}

// ThemeMembers lists the films and shows a theme matches: by tag, and by
// name too when the theme asks for it.
func (s *Store) ThemeMembers(t Theme) (members []string, ok bool) {
	if t.Rule != "" {
		return s.ruleMembers(t.Rule)
	}
	if len(t.Keywords) == 0 {
		return nil, true
	}
	args := []any{}
	marks := make([]string, len(t.Keywords))
	for i, k := range t.Keywords {
		marks[i] = "?"
		args = append(args, strings.ToLower(strings.TrimSpace(k)))
	}
	query := `SELECT DISTINCT i.id FROM item i JOIN item_value v ON v.item_id = i.id
		WHERE i.type IN ('Movie','Series') AND v.kind = 'tag' AND lower(v.value) IN (` + strings.Join(marks, ",") + `)`
	genre, gargs := genreClause(t.Genres)
	query += genre
	args = append(args, gargs...)
	ids, ok := s.idRead(query, args...)
	if !ok {
		return nil, false
	}
	if t.MatchNames {
		named, ok := s.nameMatches(t)
		if !ok {
			return nil, false
		}
		ids = append(ids, named...)
	}
	return s.inPremiereOrder(ids)
}

// genreClause narrows a query over item i to the theme's genres, if it names any.
func genreClause(genres []string) (string, []any) {
	if len(genres) == 0 {
		return "", nil
	}
	gm := make([]string, len(genres))
	args := make([]any, len(genres))
	for i, g := range genres {
		gm[i] = "?"
		args[i] = strings.ToLower(g)
	}
	return ` AND EXISTS (SELECT 1 FROM item_value g WHERE g.item_id = i.id AND g.kind = 'genre' AND lower(g.value) IN (` + strings.Join(gm, ",") + `))`, args
}

// idRead reads a list of ids. ok is false when the read failed, which is not
// the same as finding none.
func (s *Store) idRead(query string, args ...any) (ids []string, ok bool) {
	rows, err := s.DB.Query(query, args...)
	if err != nil {
		return nil, false
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		if rows.Scan(&id) != nil {
			return nil, false
		}
		ids = append(ids, id)
	}
	return ids, rows.Err() == nil
}

// ThemeCollectionFor is the collection made for a theme in one room, if any.
func (s *Store) ThemeCollectionFor(slug string, private bool, rooms LibraryRooms) string {
	rows, err := s.DB.Query(`SELECT i.id, COALESCE(i.library_id, '') FROM item i JOIN item_value v ON v.item_id = i.id
		WHERE i.type = 'BoxSet' AND v.kind = 'theme' AND v.value = ?`, slug)
	if err != nil {
		return ""
	}
	defer rows.Close()
	for rows.Next() {
		var id, lib string
		rows.Scan(&id, &lib)
		if rooms.Private[lib] == private {
			return id
		}
	}
	return ""
}

// SyncLinks makes a collection hold exactly these members.
func (s *Store) SyncLinks(id string, members []string) (added, removed int) {
	want := map[string]bool{}
	for _, m := range members {
		want[m] = true
	}
	var gone []string
	for _, m := range s.linkedMembers(id) {
		if !want[m] {
			gone = append(gone, m)
		}
	}
	if len(gone) > 0 {
		s.RemoveLinks(id, gone)
	}
	added, _ = s.AddMissingLinks(id, members)
	return added, len(gone)
}

// AddTags stores movie-database keywords as tags.
func (s *Store) AddTags(id string, tags []string) {
	for _, t := range tags {
		s.DB.Exec(`INSERT OR IGNORE INTO item_value (item_id, kind, value) VALUES (?, 'tag', ?)`, id, t)
	}
}

// UntaggedTitles are films and shows with a movie-database id but no tags,
// not yet asked about.
func (s *Store) UntaggedTitles(limit int) [][3]string {
	rows, err := s.DB.Query(`SELECT i.id, i.type, p.value FROM item i
		JOIN item_value p ON p.item_id = i.id AND p.kind = 'provider:Tmdb'
		WHERE i.type IN ('Movie','Series')
		  AND NOT EXISTS (SELECT 1 FROM item_value t WHERE t.item_id = i.id AND t.kind IN ('tag', 'keywords:checked'))
		LIMIT ?`, limit)
	if err != nil {
		return nil
	}
	defer rows.Close()
	var out [][3]string
	for rows.Next() {
		var r [3]string
		rows.Scan(&r[0], &r[1], &r[2])
		out = append(out, r)
	}
	return out
}

// ArtSources are the poster and backdrop files of the first members that
// have them, for a theme collection's artwork.
func (s *Store) ArtSources(members []string, n int) (posters, backdrops []string) {
	for _, m := range members {
		if len(posters) >= n && len(backdrops) >= n {
			break
		}
		var p, b string
		s.DB.QueryRow(`SELECT path FROM image WHERE item_id = ? AND kind = 'Primary' ORDER BY idx LIMIT 1`, m).Scan(&p)
		s.DB.QueryRow(`SELECT path FROM image WHERE item_id = ? AND kind = 'Backdrop' ORDER BY idx LIMIT 1`, m).Scan(&b)
		if p != "" && len(posters) < n {
			posters = append(posters, p)
		}
		if b != "" && len(backdrops) < n {
			backdrops = append(backdrops, b)
		}
	}
	return posters, backdrops
}
