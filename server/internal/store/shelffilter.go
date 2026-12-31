package store

import (
	"slices"
	"sort"
	"strconv"
	"strings"
)

// ShelfFilter is what a library is narrowed to: the Mac's TitleFilter, for the apps that ask.
type ShelfFilter struct {
	// Of Genres, Tags, Audio and Subtitles a title holds many at once, so two asked for
	// means both. Of the others it has one, so two means either.
	Genres, Tags, Audio, Subtitles                                               []string
	Studios, Years, Quarters, Formats, Statuses, Languages, Countries, Qualities []string
	MinRating                                                                    float64
	Watch                                                                        string // unwatched, started, watched
	Length                                                                       string // short, medium, long, epic
	Favourites, Incomplete                                                       bool
	NameFrom, Named                                                              string
}

// lengths are in minutes, the first included and the second not.
var lengths = map[string][2]int64{"short": {1, 30}, "medium": {30, 90}, "long": {90, 120}, "epic": {120, 1 << 30}}

// Keeps says whether a title is one of those asked for.
func (f ShelfFilter) Keeps(t *ShelfTitle) bool {
	for _, both := range []struct{ asked, held []string }{
		{f.Genres, t.Genres}, {f.Tags, t.Tags}, {f.Audio, t.Facts.Audio}, {f.Subtitles, t.Facts.Subtitles},
	} {
		for _, one := range both.asked {
			if !heldIn(both.held, one) {
				return false
			}
		}
	}
	for _, either := range []struct{ asked, held []string }{
		{f.Studios, t.Studios}, {f.Countries, t.Countries}, {f.Years, []string{strconv.Itoa(t.Year)}}, {f.Quarters, []string{strconv.Itoa(t.Quarter)}},
		{f.Formats, []string{t.Facts.Format}}, {f.Statuses, []string{t.Facts.Status}}, {f.Languages, []string{t.Facts.Language}},
		{f.Qualities, []string{t.Facts.Quality}},
	} {
		if len(either.asked) > 0 && !slices.ContainsFunc(either.asked, func(one string) bool { return heldIn(either.held, one) }) {
			return false
		}
	}
	if f.MinRating > 0 && t.Rating < f.MinRating || f.Favourites && !t.Favourite || f.Incomplete && !t.Incomplete {
		return false
	}
	switch strings.ToLower(f.Watch) {
	case "watched":
		if !t.Watched {
			return false
		}
	case "unwatched":
		if t.Watched {
			return false
		}
	case "started":
		if t.Watched || !t.Started {
			return false
		}
	}
	if span, known := lengths[strings.ToLower(f.Length)]; known {
		if minutes := t.Runtime / 600_000_000; minutes < span[0] || minutes >= span[1] {
			return false
		}
	}
	name := strings.ToLower(t.Name + "\n" + t.OriginalName)
	for _, word := range strings.Fields(strings.ToLower(f.Named)) {
		if !strings.Contains(name, word) {
			return false
		}
	}
	return f.NameFrom == "" || strings.ToLower(t.SortName) >= strings.ToLower(f.NameFrom)
}

func heldIn(list []string, one string) bool {
	return one != "" && slices.ContainsFunc(list, func(held string) bool { return strings.EqualFold(held, one) })
}

// Choice is a value a library can be narrowed to, and how many of its titles have it.
type Choice struct {
	Value string
	Count int
}

// mostChoices keeps a list short enough to go through: a library has thousands of tags.
const mostChoices = 200

// ShelfChoices is what there is to choose from in a library, under each of the filter's names.
// The commonest first, but years from the newest and a year's quarters as they come.
func ShelfChoices(titles []*ShelfTitle) map[string][]Choice {
	counts := map[string]map[string]int{}
	add := func(kind string, values ...string) {
		if counts[kind] == nil {
			counts[kind] = map[string]int{}
		}
		for _, v := range values {
			if v != "" && v != "0" {
				counts[kind][v]++
			}
		}
	}
	for _, t := range titles {
		add("Genres", t.Genres...)
		add("Tags", t.Tags...)
		add("Audio", t.Facts.Audio...)
		add("Subtitles", t.Facts.Subtitles...)
		add("Studios", t.Studios...)
		add("Countries", t.Countries...)
		add("Years", strconv.Itoa(t.Year))
		add("Quarters", strconv.Itoa(t.Quarter))
		add("Formats", t.Facts.Format)
		add("Statuses", t.Facts.Status)
		add("Languages", t.Facts.Language)
		add("Qualities", t.Facts.Quality)
	}
	out := map[string][]Choice{}
	for kind, values := range counts {
		list := []Choice{}
		for value, n := range values {
			list = append(list, Choice{value, n})
		}
		sort.Slice(list, func(i, j int) bool {
			a, b := list[i], list[j]
			switch {
			case kind == "Years":
				return a.Value > b.Value
			case kind == "Quarters":
				return a.Value < b.Value
			case a.Count != b.Count:
				return a.Count > b.Count
			}
			return a.Value < b.Value
		})
		out[kind] = list[:min(len(list), mostChoices)]
	}
	return out
}
