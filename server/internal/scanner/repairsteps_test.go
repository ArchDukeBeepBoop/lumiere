package scanner

import (
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"testing"
)

// The steps Repair runs, as of repairStepsVersion. A step added without raising
// RepairVersion waits for the next scan: installed, and nothing changed.
const repairStepsVersion = 13

const repairSteps = "CorrectProviderTitles DropEmptySeries FoldSeasons HealCollectionMembers MergeEmptySeries MergeTwins " +
	"RenameSeasonsCalledLikeShow RenumberSeasons SeedMatchRefresh"

func TestRegressionANewRepairStepRaisesTheVersion(t *testing.T) {
	files, _ := filepath.Glob("*.go")
	var source strings.Builder
	for _, f := range files {
		if body, err := os.ReadFile(f); err == nil && !strings.HasSuffix(f, "_test.go") {
			source.Write(body)
		}
	}
	seen := map[string]bool{}
	// The scanner's own steps take (db, log); the store's are named here.
	for _, m := range regexp.MustCompile(`:?= (\w+)\(db, log\)`).FindAllStringSubmatch(source.String(), -1) {
		seen[m[1]] = true
	}
	for _, name := range strings.Fields(repairSteps) {
		if !strings.Contains(source.String(), name+"(") {
			t.Errorf("%s is no longer run", name)
		}
	}
	var got []string
	for name := range seen {
		got = append(got, name)
	}
	slices.Sort(got)
	if strings.Join(got, " ") != ownSteps || RepairVersion != repairStepsVersion {
		t.Errorf("Repair's steps or version changed. Raise RepairVersion, then set repairStepsVersion to it and ownSteps to:\n%s", strings.Join(got, " "))
	}
}

const ownSteps = "dropGoneImages dropPhantomSeries findLostShows foldEpisodeFilms followSeasonFolders mergeDuplicateSeries reclassifyExtras releaseForNaming renumberAbsoluteMisreads renumberMisreads renumberSeasonNumbered repair reseatBySeasonNumber restoreSpecials seatLooseEpisodes seatNamedSpecials settleSeasons step unblockEpisodeNames untangleShows"
