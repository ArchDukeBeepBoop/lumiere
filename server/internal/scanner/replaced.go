package scanner

import (
	"path/filepath"
	"slices"
	"strconv"
	"strings"
	"unicode"

	"lumiere-server/internal/safefs"
)

// A video made smaller comes under another name, or in another container: to the scan, one file
// deleted and a stranger added. It is the same title, so it keeps its day in the library, its
// place and its pictures. The old file may still be there, or have gone some scans ago.

// kept is one video the library has or lately had.
type kept struct {
	id, path, typ, name, show, added string
	season, episode, row             int // row: in the order they were first seen
	extra, gone, taken               bool
	seconds                          float64
	bytes                            int64

	shows []string // what its show is called: by its row, and by its folder
	year  int      // in the folder's name
	title string   // the file's name without the technical part, once asked for
}

// kinship is how surely two files are one video.
type kinship int

const (
	stranger kinship = iota
	sameNumber
	sameName
)

// lengthsApart is how far two running times of one video may be from each other: converters cut
// a second or two, and credits get trimmed. As in the app's list of copies.
const lengthsApart = 0.03

func sameLength(a, b float64) bool {
	return a > 0 && b > 0 && max(a, b)-min(a, b) <= lengthsApart*max(a, b)
}

// plain is a title without what two spellings of it differ by.
func plain(title string) string {
	return strings.Map(func(r rune) rune {
		if unicode.IsLetter(r) || unicode.IsNumber(r) {
			return unicode.ToLower(r)
		}
		return -1
	}, title)
}

// stem is a file's name. Whittle calls a copy it leaves beside the original "Name (smaller)".
func stem(path string) string {
	return strings.TrimSuffix(strings.TrimSuffix(filepath.Base(path), filepath.Ext(path)), " (smaller)")
}

func (k *kept) cleaned() string {
	if k.title == "" {
		title, year := CleanTitle(stem(k.path))
		k.title = plain(title) + "|" + strconv.Itoa(year)
	}
	return k.title
}

// videos are a library's, those that lately left it included.
type videos struct {
	root     string
	all      []*kept
	folders  map[string]string // of the shows that have a row
	standing map[string]bool
}

// stands says that a show is still here: it has a row, and its folder is not known to be gone.
func (v *videos) stands(show string) bool {
	folder, ok := v.folders[show]
	if !ok {
		return false
	}
	is, asked := v.standing[show]
	if !asked {
		is = folder == "" || !safefs.Gone(folder)
		v.standing[show] = is
	}
	return is
}

// sameShow: two shows of one name, a remake and its original, are two for as long as both are here.
func (v *videos) sameShow(a, b *kept) bool {
	if a.show == b.show {
		return a.show != ""
	}
	return !(v.stands(a.show) && v.stands(b.show)) && (a.year == b.year || a.year == 0 || b.year == 0) &&
		slices.ContainsFunc(a.shows, func(name string) bool { return name != "" && slices.Contains(b.shows, name) })
}

func (v *videos) kin(a, b *kept) kinship {
	switch {
	case a.path == b.path || a.typ != b.typ || a.extra != b.extra || !sameLength(a.seconds, b.seconds):
		return stranger
	case a.extra || a.typ == "Video":
		if filepath.Dir(a.path) == filepath.Dir(b.path) && strings.EqualFold(stem(a.path), stem(b.path)) {
			return sameName
		}
	case a.typ == "Movie":
		if a.cleaned() == b.cleaned() {
			return sameName
		}
	case a.season == b.season && v.sameShow(a, b):
		if a.cleaned() == b.cleaned() {
			return sameName
		}
		if a.episode > 0 && a.episode == b.episode && v.onlyOne(a, b) {
			return sameNumber
		}
	}
	return stranger
}

// onlyOne: no third video has their number. 259 pairs of episodes here share one, and are two.
func (v *videos) onlyOne(a, b *kept) bool {
	return !slices.ContainsFunc(v.all, func(k *kept) bool {
		return k.path != a.path && k.path != b.path && k.typ == "Episode" && !k.extra &&
			k.episode == a.episode && k.season == a.season && v.sameShow(a, k)
	})
}

// like is the video this one is another copy of, the longest in the library of those that will do.
func (v *videos) like(one *kept, will func(*kept, kinship) bool) *kept {
	var found *kept
	for _, k := range v.all {
		if (found == nil || k.added < found.added) && will(k, stranger) {
			if kin := v.kin(one, k); kin != stranger && will(k, kin) {
				found = k
			}
		}
	}
	return found
}
