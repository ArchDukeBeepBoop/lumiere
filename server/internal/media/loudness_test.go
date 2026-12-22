package media

import "testing"

func TestLoudnessIsTheSummarysIntegratedLevel(t *testing.T) {
	got, err := ParseLoudness("[Parsed_ebur128_0 @ 0x7f] Summary:\n\n  Integrated loudness:\n    I:          -9.3 LUFS\n    Threshold: -19.5 LUFS\n\n  Loudness range:\n    LRA:         5.0 LU\n")
	if err != nil || got != -9.3 {
		t.Fatalf("got %v, %v", got, err)
	}
	for _, bad := range []string{"", "Error opening input", "    I:         -70.0 LUFS\n"} {
		if v, err := ParseLoudness(bad); err == nil {
			t.Errorf("%q read as %v; no answer is not a level", bad, v)
		}
	}
}
