package store

import "testing"

// Shapes from the library, with made-up show names.
func TestParseSpecial(t *testing.T) {
	cases := []struct {
		path   string
		number int
		ok     bool
	}{
		{"/A/Paper Tower/Season 2/Paper Tower - Special 1 - Side Story One.mkv", 1, true},
		{"/A/Camp Show/Season 1/Camp Show - Special 15 - Room Camp - Episode 1 Tuna.mkv", 15, true},
		{"/A/Love Show/Season 1/Love Show - SP01E03 Chapter 110.mkv", 3, true},
		{"/A/Mech/Season 1/Mech OVA 2.mkv", 2, true},
		{"/A/Mech/Season 1/Mech [SP04].mkv", 4, true},
		// The word inside a title is not a special.
		{"/A/Show/Season 1/Show - 1x05 - A Special Day.mkv", 0, false},
		{"/A/Show/Season 1/Show - Special Delivery 3.mkv", 0, false},
		{"/A/Show/Season 1/Spaceship 01.mkv", 0, false},
		// Stated numbering wins.
		{"/A/Show/Season 1/Show S01E04 - OVA 1.mkv", 0, false},
	}
	for _, c := range cases {
		n, ok := ParseSpecial(c.path)
		if n != c.number || ok != c.ok {
			t.Errorf("%s: got %d %v, want %d %v", c.path, n, ok, c.number, c.ok)
		}
	}
}

func TestJudgeProviderTitle(t *testing.T) {
	files := []string{"A World without Books", "Life Improvement and My Stone Slate",
		"Apprentice Priestess", "Blue Robes and Uncommon Sense", "I've Become a Noble"}
	cases := []struct {
		provider, own string
		want          TitleVerdict
	}{
		{"A World Without Books", "A World without Books", TitleMatches},
		// Honest rewording is the same episode.
		{"Life Improvements and Slates", "Life Improvement and My Stone Slate", TitleMatches},
		// Season two given season four's title: another file's.
		{"I've Become a Noble", "Apprentice Priestess", TitleShifted},
		// A translation no other file carries: trusted.
		{"Destinies Converge", "Blue Robes and Uncommon Sense", TitleMatches},
		{"Episode 4", "Blue Robes and Uncommon Sense", TitleGeneric},
	}
	for _, c := range cases {
		if got := JudgeProviderTitle(c.provider, c.own, files); got != c.want {
			t.Errorf("%q vs %q: got %v, want %v", c.provider, c.own, got, c.want)
		}
	}
}
