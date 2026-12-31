// Package leaks looks through the files kept about Lumiere for the private room's titles and
// people, which belong in none of them. It says how many and where, never which.
package leaks

import (
	"bytes"
	"os"
	"strconv"
	"strings"
	"sync"
	"unicode"
	"unicode/utf8"
)

// Finder knows the names to look for, as words: "Some.Show_Name" is "some show name".
type Finder struct {
	byFirst map[string][]*name
	// Count is how many names can be told from ordinary words.
	Count int
}

type name struct {
	words []string
	// ordinary is one that a title of the main room has in it as well.
	ordinary bool
}

// span is where one word is in a text.
type span struct{ from, to int }

// NewFinder takes titles and people, of which it keeps those that can be told from ordinary
// words, and the libraries' own names, which are few and nearly all kept.
func NewFinder(names, libraries []string) *Finder {
	f := &Finder{byFirst: map[string][]*name{}}
	seen := map[string]bool{}
	add := func(n string, wanted func([]string) bool) {
		text := fold([]byte(n))
		var words []string
		for _, w := range wordsOf(text, nil) {
			words = append(words, string(text[w.from:w.to]))
		}
		key := strings.Join(words, " ")
		if len(words) == 0 || seen[key] || !wanted(words) {
			return
		}
		seen[key] = true
		f.byFirst[words[0]] = append(f.byFirst[words[0]], &name{words: words})
		f.Count++
	}
	for _, n := range names {
		add(n, tells)
	}
	for _, n := range libraries {
		add(n, func(words []string) bool { return len(strings.Join(words, "")) >= 5 })
	}
	return f
}

// Forget leaves out every name found in text: a title of the main room, which may be anywhere.
func (f *Finder) Forget(text string) {
	f.each([]byte(text), func(n *name, _ span) {
		if !n.ordinary {
			n.ordinary = true
			f.Count--
		}
	})
}

// In is how many of the names are in text.
func (f *Finder) In(text []byte) int {
	held := map[*name]bool{}
	f.each(text, func(n *name, _ span) { held[n] = true })
	return len(held)
}

// each calls found for every name in text, with its place.
func (f *Finder) each(text []byte, found func(*name, span)) {
	plain, at := unescaped(text)
	folded := fold(plain)
	words := wordsOf(folded, nil)
	for i, w := range words {
		for _, n := range f.byFirst[string(folded[w.from:w.to])] {
			if n.ordinary || i+len(n.words) > len(words) {
				continue
			}
			if last := i + len(n.words) - 1; together(folded, words[i:last+1], n.words) {
				place := span{w.from, words[last].to}
				if at != nil {
					place = span{at[place.from], at[place.to]}
				}
				found(n, place)
			}
		}
	}
}

// unescaped reads an address's "%20" as what it stands for, and says where in b each byte of
// the answer was. Both are as they came where nothing is escaped.
func unescaped(b []byte) (plain []byte, at []int) {
	if bytes.IndexByte(b, '%') < 0 {
		return b, nil
	}
	plain, at = make([]byte, 0, len(b)), make([]int, 0, len(b)+1)
	for i := 0; i < len(b); i++ {
		at = append(at, i)
		if b[i] == '%' && i+2 < len(b) {
			if c, err := strconv.ParseUint(string(b[i+1:i+3]), 16, 8); err == nil {
				plain = append(plain, byte(c))
				i += 2
				continue
			}
		}
		plain = append(plain, b[i])
	}
	return plain, append(at, len(b))
}

// together is whether these places hold this name, with only a little punctuation between its
// words: in a log, one value's end and the next one's beginning are not a name.
func together(text []byte, at []span, want []string) bool {
	for i, w := range want {
		if string(text[at[i].from:at[i].to]) != w {
			return false
		}
		if i > 0 {
			gap := text[at[i-1].to:at[i].from]
			if len(gap) > 5 || bytes.ContainsAny(gap, "=\"\n\x00") {
				return false
			}
		}
	}
	return true
}

// fold lower-cases without moving anything: a place in what it returns is the same place in b.
func fold(b []byte) []byte {
	out := bytes.Clone(b)
	for i := 0; i < len(out); {
		if c := out[i]; c < utf8.RuneSelf {
			if 'A' <= c && c <= 'Z' {
				out[i] = c + 'a' - 'A'
			}
			i++
			continue
		}
		r, n := utf8.DecodeRune(out[i:])
		if l := unicode.ToLower(r); l != r && utf8.RuneLen(l) == n {
			utf8.EncodeRune(out[i:], l)
		}
		i += n
	}
	return out
}

// wordsOf is where the runs of letters and digits are.
func wordsOf(text []byte, into []span) []span {
	start := -1
	end := func(at int) {
		if start >= 0 {
			into = append(into, span{start, at})
			start = -1
		}
	}
	for i := 0; i < len(text); {
		c := text[i]
		r, n := rune(c), 1
		if c >= utf8.RuneSelf {
			r, n = utf8.DecodeRune(text[i:])
		}
		if r != utf8.RuneError && (unicode.IsLetter(r) || unicode.IsNumber(r) || unicode.IsMark(r)) {
			if start < 0 {
				start = i
			}
		} else {
			end(i)
		}
		i += n
	}
	end(len(text))
	return into
}

// tells is whether a name can be told from the words any file is made of.
func tells(words []string) bool {
	letters, telling := 0, 0
	for _, w := range words {
		if len(w) > 1 && !plain[w] && strings.IndexFunc(w, unicode.IsLetter) >= 0 {
			telling++
		}
		letters += utf8.RuneCountInString(w)
	}
	switch {
	case telling == 0:
		return false
	case len(words) > 1:
		return telling > 1 && letters >= 10
	case words[0][0] >= utf8.RuneSelf:
		return letters >= 4 // one word is all a Japanese title is
	default:
		return letters >= 8 && !inDictionary(words[0])
	}
}

// inDictionary is whether this is an English word, in the plural and in British spelling too.
// Everything is where there is no dictionary: then single words are not looked for.
func inDictionary(word string) bool {
	known := dictionary()
	if len(known) == 0 {
		return true
	}
	for _, w := range []string{word, strings.ReplaceAll(word, "our", "or")} {
		for _, ending := range []string{"", "s", "es", "d", "ed", "ing"} {
			stem, has := strings.CutSuffix(w, ending)
			if has && (known[stem] || known[stem+"e"]) {
				return true
			}
		}
	}
	return false
}

// plain are words that make no name by themselves.
var plain = func() map[string]bool {
	set := map[string]bool{}
	for _, w := range strings.Fields(`the a an of and in on at to for with by from is my your part vol volume chapter
		episode episodes ep season seasons series special specials extra extras movie movies film films video videos
		ova ona oad tv trailer trailers sample clip clips disc disk dvd bd new folder untitled live action first last
		all best top collection collections edition version uncut remastered english japanese dub sub subbed dubbed`) {
		set[w] = true
	}
	return set
}()

// dictionary is macOS's list of English words.
var dictionary = sync.OnceValue(func() map[string]bool {
	raw, _ := os.ReadFile("/usr/share/dict/words")
	set := map[string]bool{}
	for _, w := range strings.Fields(strings.ToLower(string(raw))) {
		set[w] = true
	}
	return set
})
