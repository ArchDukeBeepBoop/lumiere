package scanner

import (
	"fmt"
	"testing"
)

// However a smaller copy comes in, it is told what it freed; a larger one frees nothing.
func TestWhatASmallerCopyFreedIsKept(t *testing.T) {
	const old, big = "Show/Season 1/Show - S01E01 The Bridge.mkv", smaller * 3
	for _, c := range []struct {
		name string
		do   func(s *Scanner, root string)
		want string
	}{
		{"in the old one's place", func(s *Scanner, root string) {
			drop(t, root, old)
			put(t, root, "Show/Season 1/Show - S01E01 The Bridge.mp4", smaller)
		}, fmt.Sprint(big, " ", smaller)},
		{"some scans later", func(s *Scanner, root string) {
			drop(t, root, old)
			scanFor(t, s, root)
			put(t, root, "Show/Season 1/Show.S01E01.The.Bridge.x265.mkv", smaller)
		}, fmt.Sprint(big, " ", smaller)},
		{"beside it, until it goes", func(s *Scanner, root string) {
			put(t, root, "Show/Season 1/Show - S01E01 The Bridge (smaller).mkv", smaller)
			scanFor(t, s, root)
			drop(t, root, old)
		}, fmt.Sprint(big, " ", smaller)},
		{"over the old one", func(s *Scanner, root string) { put(t, root, old, smaller) }, fmt.Sprint(big, " ", smaller)},
		{"beside it, and it stays", func(s *Scanner, root string) {
			put(t, root, "Show/Season 1/Show - S01E01 The Bridge (smaller).mkv", smaller)
		}, ""},
		{"a larger one over it", func(s *Scanner, root string) { put(t, root, old, big*2) }, ""},
		{"only moved", func(s *Scanner, root string) {
			drop(t, root, old)
			put(t, root, "Show/Season 1/Show - S01E01.mkv", big)
		}, ""},
	} {
		t.Run(c.name, func(t *testing.T) {
			s, _, root := converting(t, old, "Else/Season 1/Else - S01E01.mkv", "Else/Season 1/Else - S01E02.mkv", "Else/Season 1/Else - S01E03.mkv")
			put(t, root, old, big)
			scanFor(t, s, root)
			change(t, s, `DELETE FROM made_smaller`)
			c.do(s, root)
			scanFor(t, s, root)
			if got := ask(t, s, `SELECT COALESCE(group_concat(was_bytes || ' ' || now_bytes), '') FROM made_smaller`); got != c.want {
				t.Errorf("kept %q, want %q", got, c.want)
			}
			if n := ask(t, s, `SELECT count(*) FROM made_smaller m WHERE NOT EXISTS (SELECT 1 FROM item i WHERE i.id = m.item_id)`); n != "0" {
				t.Error("kept under an id that is no title's")
			}
		})
	}
}
