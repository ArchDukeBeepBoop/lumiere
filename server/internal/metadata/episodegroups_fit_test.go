package metadata

import "testing"

func TestFitCountsSeasonsWhoseSizesMatch(t *testing.T) {
	local := map[int]int{0: 3, 1: 26, 2: 25, 3: 13}
	if f := Fit(local, map[int]int{1: 26, 2: 25, 3: 13}); f != 1 {
		t.Errorf("a perfect order fits %.2f", f)
	}
	if f := Fit(local, map[int]int{1: 52, 2: 12}); f != 0 {
		t.Errorf("a different split fits %.2f", f)
	}
	if f := Fit(local, map[int]int{1: 26, 2: 12, 3: 13}); f < 0.66 || f > 0.67 {
		t.Errorf("two of three fits %.2f", f)
	}
}

func TestRegressionAShowStillAiringCanFitAnOrder(t *testing.T) {
	// As a Reincarnated Aristocrat: 12, 12 and the 8 of season 3 aired so far,
	// against TMDB's Seasons (Production) of 12, 12, 12 and an empty Specials.
	// Every count had to match, so nothing being broadcast could ever fit.
	group := map[int]int{0: 0, 1: 12, 2: 12, 3: 12}
	if f := Fit(map[int]int{1: 12, 2: 12, 3: 8}, group); f != 1 {
		t.Errorf("an airing show fits %.2f", f)
	}
	// Only the newest season may be short; a short earlier one is a mismatch.
	if f := Fit(map[int]int{1: 10, 2: 12, 3: 12}, group); f < 0.66 || f > 0.67 {
		t.Errorf("a short first season fits %.2f", f)
	}
	// A lone season has nothing before it to go by.
	if f := Fit(map[int]int{1: 8}, group); f != 0 {
		t.Errorf("a lone short season fits %.2f", f)
	}
	// More than the part is never a fit.
	if f := Fit(map[int]int{1: 12, 2: 12, 3: 13}, group); f > 0.67 {
		t.Errorf("an overfull newest season fits %.2f", f)
	}
}
