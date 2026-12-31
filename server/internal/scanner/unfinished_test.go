package scanner

import (
	"os"
	"path/filepath"
	"testing"
)

const noLength = `{"format":{"format_name":"matroska,webm"},"streams":[{"index":0,"codec_type":"video","codec_name":"hevc"}]}`

// regression: The Mystic Archives of Dantalian 1x05 plays to its end and states no length,
// so it had no resume point and never counted as watched.
func TestRegressionAFileThatStatesNoLengthIsMeasured(t *testing.T) {
	s := testScanner(t)
	root := t.TempDir()
	film := filepath.Join(root, "Film (2001).mkv")
	if err := os.WriteFile(film, make([]byte, minimumMediaBytes+1), 0o644); err != nil {
		t.Fatal(err)
	}
	tool := filepath.Join(t.TempDir(), "ffprobe")
	script := "#!/bin/sh\ncase \"$*\" in *packet=pts_time*) printf '0.000000\\n1422.500000,\\nN/A\\n1422.400000\\n'; exit 0;; esac\necho '" + noLength + "'\n"
	if err := os.WriteFile(tool, []byte(script), 0o755); err != nil {
		t.Fatal(err)
	}
	s.FFprobe = tool
	scan(t, s, "lib", root)
	if n := count(t, s, `SELECT COALESCE(runtime_ticks, 0) FROM item WHERE path LIKE '%Film (2001).mkv'`); n != 14225000000 {
		t.Errorf("a length of %d, want the last picture's 1422.5 seconds", n)
	}
}

func TestRegressionAnEmptyDownloadIsNamedAsOne(t *testing.T) {
	s := testScanner(t)
	root := t.TempDir()
	empty, broken := filepath.Join(root, "Empty (2001).mkv"), filepath.Join(root, "Broken (2002).mkv")
	body := make([]byte, minimumMediaBytes+1)
	if err := os.WriteFile(empty, body, 0o644); err != nil {
		t.Fatal(err)
	}
	body[0] = 'x'
	if err := os.WriteFile(broken, body, 0o644); err != nil {
		t.Fatal(err)
	}
	probe := newFakeProbe(t, "")
	s.FFprobe = probe.tool
	scan(t, s, "lib", root)
	fillStreams(s.Store, probe.tool, 10)
	issues, err := s.Store.Health()
	if err != nil {
		t.Fatal(err)
	}
	why := map[string]string{}
	for _, issue := range issues {
		if issue.Kind == "Unreadable" {
			for _, sample := range issue.Samples {
				why[sample.Path] = sample.Why
			}
		}
	}
	if len(why) != 2 || why[empty] != "empty" || why[broken] != "" {
		t.Errorf("Library Health says %q", why)
	}
}
