package scanner

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// fakeProbe is an ffprobe that answers from a file, and fails on one it cannot read, as
// the real one does. Every file it is asked about is written down.
type fakeProbe struct{ tool, answer, asked string }

func newFakeProbe(t *testing.T, answer string) fakeProbe {
	t.Helper()
	dir := t.TempDir()
	p := fakeProbe{filepath.Join(dir, "ffprobe"), filepath.Join(dir, "answer"), filepath.Join(dir, "asked")}
	script := "#!/bin/sh\nfor f; do :; done\necho \"$f\" >> '" + p.asked + "'\n" +
		"head -c 1 \"$f\" > /dev/null 2>&1 || exit 1\n[ -s '" + p.answer + "' ] || exit 1\ncat '" + p.answer + "'\n"
	if err := os.WriteFile(p.tool, []byte(script), 0o755); err != nil {
		t.Fatal(err)
	}
	p.says(t, answer)
	return p
}

func (p fakeProbe) says(t *testing.T, answer string) {
	t.Helper()
	if err := os.WriteFile(p.answer, []byte(answer), 0o644); err != nil {
		t.Fatal(err)
	}
}

func (p fakeProbe) times() int {
	body, _ := os.ReadFile(p.asked)
	return strings.Count(string(body), "\n")
}

const twoMinutes = `{"format":{"format_name":"matroska,webm","duration":"120.0","tags":{"title":"Song","album":"Album","genre":"Jazz"}},
 "chapters":[{"start_time":"0.0","tags":{"title":"Opening"}}],"streams":[{"index":0,"codec_type":"audio","codec_name":"aac"}]}`
