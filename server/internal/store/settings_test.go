package store

import (
	"testing"
)

func TestWatchedPercentMovesTheResumeCutoff(t *testing.T) {
	s := resumeFixture(t)
	v := s.Settings()
	v.WatchedPercent = 96
	s.SetSettings(v)
	items, _ := s.Resume(true, 20)
	found := false
	for _, it := range items {
		found = found || it.ID == "credits"
	}
	if !found {
		t.Error("at 96%, an episode stopped at 95% is still being watched")
	}
}

func TestStopPastTheWatchedPointMarksIt(t *testing.T) {
	s := resumeFixture(t)
	if done, _ := s.FinishIfWatched("half", 92); !done {
		t.Fatal("92 of 100 is past 90%")
	}
	if done, _ := s.FinishIfWatched("unknown", 92); done {
		t.Error("no runtime, no percentage")
	}
	var played int
	s.DB.QueryRow(`SELECT played FROM user_data WHERE item_id = 'half'`).Scan(&played)
	if played != 1 {
		t.Error("not marked")
	}
}

func TestResumeWeeksDropsAbandoned(t *testing.T) {
	s := resumeFixture(t)
	v := s.Settings()
	v.ResumeWeeks = 1
	s.SetSettings(v)
	if items, _ := s.Resume(true, 20); len(items) != 0 {
		t.Errorf("rows from September are past a week: %d left", len(items))
	}
}
