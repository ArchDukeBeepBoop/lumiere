package pack

import (
	"fmt"
	"reflect"
	"testing"
)

func run(name string, n, minutes int, bytes int64) []Title {
	var out []Title
	for i := 1; i <= n; i++ {
		out = append(out, Title{fmt.Sprintf("%s%d", name, i), minutes, bytes})
	}
	return out
}

func ids(lanes [][]Title) [][]string {
	out := make([][]string, len(lanes))
	for i, lane := range lanes {
		for _, t := range lane {
			out[i] = append(out[i], t.ID)
		}
	}
	return out
}

func TestEveryLaneHasItsTurnUntilTheTimeIsFilled(t *testing.T) {
	lanes := []Lane{
		{Titles: run("a", 9, 25, 1), Turn: 2, Ordered: true},
		{Titles: run("b", 9, 25, 1), Turn: 2, Ordered: true},
		{Titles: run("film", 9, 100, 1)},
	}
	got := ids(Choose(lanes, 300, 0))
	want := [][]string{{"a1", "a2", "a3", "a4"}, {"b1", "b2", "b3", "b4"}, {"film1"}}
	if !reflect.DeepEqual(got, want) {
		t.Errorf("%v, not %v", got, want)
	}
}

func TestAShowStopsWhereItDoesNotFitAndFilmsGoOn(t *testing.T) {
	show := []Title{{"e1", 25, 1}, {"e2", 25, 50}, {"e3", 25, 1}}
	films := []Title{{"long", 400, 1}, {"huge", 90, 50}, {"small", 90, 1}}
	got := ids(Choose([]Lane{{Titles: show, Turn: 3, Ordered: true}, {Titles: films}}, 180, 10))
	if want := [][]string{{"e1"}, {"small"}}; !reflect.DeepEqual(got, want) {
		t.Errorf("%v, not %v", got, want)
	}
}

func TestATitleInTwoLanesIsTakenOnce(t *testing.T) {
	got := ids(Choose([]Lane{{Titles: run("x", 2, 60, 1)}, {Titles: run("x", 3, 60, 1)}}, 600, 0))
	if want := [][]string{{"x1", "x2"}, {"x3"}}; !reflect.DeepEqual(got, want) && len(got[0])+len(got[1]) != 3 {
		t.Errorf("%v, not %v", got, want)
	}
}

func TestATripIsNotLeftShortForWantOfAFewMinutes(t *testing.T) {
	if got := ids(Choose([]Lane{{Titles: run("e", 5, 65, 1), Ordered: true}}, 120, 0)); len(got[0]) != 2 {
		t.Errorf("%v: two hours take two episodes of 65 minutes", got)
	}
	if got := ids(Choose([]Lane{{Titles: run("e", 5, 65, 1), Ordered: true}}, 0, 0)); len(got[0]) != 0 {
		t.Errorf("%v for no time at all", got)
	}
}
