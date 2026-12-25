package store

import "strings"

// What each source calls a thing, in the one word the filters use.

func plainStatus(raw string) string {
	switch strings.ToLower(raw) {
	case "releasing", "returning series":
		return "airing"
	case "finished", "ended", "released":
		return "finished"
	case "not_yet_released", "planned", "in production", "post production", "rumored", "pilot":
		return "upcoming"
	case "cancelled", "canceled":
		return "cancelled"
	case "hiatus":
		return "hiatus"
	}
	return ""
}

func plainFormat(kind, raw string) string {
	switch raw {
	case "TV", "OVA", "ONA":
		return raw
	case "TV_SHORT":
		return "TV Short"
	case "MOVIE":
		return "Film"
	case "SPECIAL":
		return "Special"
	case "MUSIC":
		return "Music"
	}
	return map[string]string{"Movie": "Film", "Series": "TV", "Video": "Video"}[kind]
}

// quality goes by the longer side of a widescreen frame, so a film with its
// black bars cut off is still 1080p, and by height for an old 4:3 one.
func quality(width, height int) string {
	switch {
	case width >= 3200 || height >= 1900:
		return "4K"
	case width >= 1800 || height >= 1000:
		return "1080p"
	case width >= 1200 || height >= 700:
		return "720p"
	case width > 0:
		return "SD"
	}
	return ""
}

var languageCodes = map[string]string{
	"eng": "en", "jpn": "ja", "spa": "es", "fre": "fr", "fra": "fr", "ger": "de", "deu": "de", "por": "pt",
	"ita": "it", "ara": "ar", "chi": "zh", "zho": "zh", "kor": "ko", "rus": "ru", "ind": "id", "may": "ms",
	"msa": "ms", "tha": "th", "vie": "vi", "pol": "pl", "dut": "nl", "nld": "nl", "tur": "tr", "swe": "sv",
	"nor": "no", "nob": "no", "nno": "no", "dan": "da", "fin": "fi", "gre": "el", "ell": "el", "heb": "he",
	"hin": "hi", "hun": "hu", "cze": "cs", "ces": "cs", "rum": "ro", "ron": "ro", "ukr": "uk", "bul": "bg",
	"hrv": "hr", "slo": "sk", "slk": "sk", "slv": "sl", "srp": "sr", "cat": "ca", "tam": "ta", "tel": "te",
	"ben": "bn", "fil": "fil", "tgl": "tl", "est": "et", "lav": "lv", "lit": "lt", "ice": "is", "isl": "is",
	"per": "fa", "fas": "fa", "baq": "eu", "eus": "eu", "glg": "gl",
}

// plainLanguage is a file's language in two letters, or "" where the file does
// not say. "pt-BR" is Portuguese here: the filter is for what can be followed.
func plainLanguage(raw string) string {
	raw, _, _ = strings.Cut(strings.ReplaceAll(strings.ToLower(raw), "_", "-"), "-")
	switch raw {
	case "", "und", "unk", "mis", "mul", "zxx", "qaa":
		return ""
	}
	if code, ok := languageCodes[raw]; ok {
		return code
	}
	return raw
}
