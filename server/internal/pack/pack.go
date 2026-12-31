// Package pack chooses what to take on a trip: enough to watch for the time there
// is, in the room there is. It reads nothing itself.
package pack

// Title is one thing that could be taken.
type Title struct {
	ID      string
	Minutes int
	Bytes   int64
}

// Lane is what is taken in order: a show's episodes from the next one on, or films
// from the likeliest down.
type Lane struct {
	Titles []Title
	// Turn is how many are taken before the next lane has its turn.
	Turn int
	// Ordered lanes end at the first title that can't be taken: nobody wants episode 5
	// without episode 4. In the others the next one down is tried.
	Ordered bool
}

// over is how many minutes a trip may be overshot by, so that an hour short is not
// left empty for want of five minutes.
const over = 15

// Choose takes from each lane in turn until the time is filled or the room is. The
// answer is by lane, in each lane's own order. No bytes given means no limit.
func Choose(lanes []Lane, minutes int, bytes int64) [][]Title {
	taken := make([][]Title, len(lanes))
	at := make([]int, len(lanes))
	had := map[string]bool{}
	left, room := minutes+over, bytes
	for going := true; going; {
		going = false
		for i, lane := range lanes {
			for turn := 0; turn < max(1, lane.Turn) && at[i] < len(lane.Titles) && left > over; {
				t := lane.Titles[at[i]]
				at[i]++
				if had[t.ID] {
					continue
				}
				if t.Minutes > left || (bytes > 0 && t.Bytes > room) {
					if lane.Ordered {
						at[i] = len(lane.Titles)
					}
					continue
				}
				had[t.ID] = true
				taken[i] = append(taken[i], t)
				left -= t.Minutes
				room -= t.Bytes
				turn++
				going = true
			}
		}
	}
	return taken
}
