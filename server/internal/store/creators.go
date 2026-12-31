package store

import (
	"encoding/json"
	"strconv"
	"strings"

	"lumiere-server/internal/anilist"
)

// MetaWomenCreators is "off" when the collection of anime by women authors
// is not wanted; on by default.
const MetaWomenCreators = "women_creators"

// WomenCreatorsOn says whether the collection is kept.
func (s *Store) WomenCreatorsOn() bool {
	v, _ := s.Meta(MetaWomenCreators)
	return v != "off"
}

// AniListCredits is an entry's cached staff; false when never asked.
func (s *Store) AniListCredits(id int) ([]anilist.Credit, bool) {
	raw, err := s.Meta("anilist:credits:" + strconv.Itoa(id))
	if err != nil || raw == "" {
		return nil, false
	}
	var out []anilist.Credit
	return out, json.Unmarshal([]byte(raw), &out) == nil
}

// SaveAniListCredits caches an entry's staff, an empty list included.
func (s *Store) SaveAniListCredits(id int, credits []anilist.Credit) {
	if credits == nil {
		credits = []anilist.Credit{}
	}
	data, _ := json.Marshal(credits)
	s.SetMeta("anilist:credits:"+strconv.Itoa(id), string(data))
}

// Shelf is a named row inside a collection.
type Shelf struct {
	Name string
	Ids  []string
}

// SetShelves records the rows a collection's members sit in, replacing any
// before. A member in no row falls back to the app's own grouping.
func (s *Store) SetShelves(collection string, shelves []Shelf) error {
	data, err := json.Marshal(shelves)
	if err != nil {
		return err
	}
	return s.SetItemValue(collection, "shelves", string(data))
}

// Shelves are a collection's named rows, in order; empty when it has none.
func (s *Store) Shelves(collection string) ([]Shelf, error) {
	out := []Shelf{}
	raw, err := s.ItemValue(collection, "shelves")
	if err != nil || raw == "" {
		return out, err
	}
	return out, json.Unmarshal([]byte(raw), &out)
}

// MetaWomenStaff lists, by AniList staff id, authors counted as women
// whatever AniList records — a group like CLAMP, which no gender fits.
const MetaWomenStaff = "women_creators_staff"

// clampStaff is CLAMP on AniList: four women, credited as one.
const clampStaff = 96877

// WomenStaff is that list; CLAMP until someone changes it.
func (s *Store) WomenStaff() (map[int]bool, error) {
	out := map[int]bool{}
	raw, err := s.Meta(MetaWomenStaff)
	if err != nil {
		return nil, err
	}
	if raw == "" {
		out[clampStaff] = true
		return out, nil
	}
	for _, v := range strings.Split(raw, ",") {
		if id, err := strconv.Atoi(strings.TrimSpace(v)); err == nil && id > 0 {
			out[id] = true
		}
	}
	return out, nil
}

// SetWomenStaff replaces the list; an empty one stays empty ("none").
func (s *Store) SetWomenStaff(ids []int) error {
	parts := []string{"none"}
	for _, id := range ids {
		parts = append(parts, strconv.Itoa(id))
	}
	if len(ids) > 0 {
		parts = parts[1:]
	}
	return s.SetMeta(MetaWomenStaff, strings.Join(parts, ","))
}

// WikidataGender is what Wikidata answered for an AniList staff id —
// "woman", "man", "unknown", or "absent" when it has no such person; false
// when never asked.
func (s *Store) WikidataGender(staff int) (string, bool) {
	raw, err := s.Meta("wikidata:gender:" + strconv.Itoa(staff))
	return raw, err == nil && raw != ""
}

func (s *Store) SaveWikidataGender(staff int, gender string) {
	s.SetMeta("wikidata:gender:"+strconv.Itoa(staff), gender)
}
