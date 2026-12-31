package leaks

import (
	"bytes"
	"unicode/utf16"
)

// texts are the runs of text in a file: the whole of it, or each string of a binary property
// list, which is what macOS keeps settings in. There a string follows its length with no gap,
// so "Harbour" would be read as "WHarbour", and one with an accent has two bytes a letter.
func texts(b []byte) [][]byte {
	whole := [][]byte{b}
	if !bytes.HasPrefix(b, []byte("bplist0")) || len(b) < 40 {
		return whole
	}
	// The end of the file says where the table is that says where each value is.
	end := b[len(b)-32:]
	width, count, table := int(end[6]), number(end[8:16]), number(end[24:32])
	if width == 0 || count > len(b) || len(cut(b, table, count*width)) == 0 {
		return whole
	}
	var out [][]byte
	for i := range count {
		at := number(cut(b, table+i*width, width))
		if at >= table {
			return whole
		}
		kind, n := b[at]&0xF0, int(b[at]&0x0F)
		at++
		if n == 15 { // a longer one's length is a number of its own
			size := 1 << (b[at] & 0x0F)
			n = number(cut(b, at+1, size))
			at += 1 + size
		}
		switch kind {
		case 0x40: // data, which may be such a list itself
			out = append(out, texts(cut(b, at, n))...)
		case 0x50:
			out = append(out, cut(b, at, n))
		case 0x60:
			wide := cut(b, at, 2*n)
			units := make([]uint16, 0, n)
			for j := 0; j+1 < len(wide); j += 2 {
				units = append(units, uint16(wide[j])<<8|uint16(wide[j+1]))
			}
			out = append(out, []byte(string(utf16.Decode(units))))
		}
	}
	return out
}

// cut is n bytes of b from a place on, or nothing where b does not have them.
func cut(b []byte, from, n int) []byte {
	if from < 0 || n < 0 || from > len(b) || n > len(b)-from {
		return nil
	}
	return b[from : from+n]
}

// number reads a whole number, largest byte first. One too large for any place is -1.
func number(b []byte) int {
	n := 0
	for _, c := range b {
		if n >= 1<<40 {
			return -1
		}
		n = n<<8 | int(c)
	}
	return n
}
