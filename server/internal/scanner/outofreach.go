package scanner

import (
	"context"
	"errors"
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"

	"lumiere-server/internal/media"
	"lumiere-server/internal/safefs"
)

// Not found, and not readable, are not answers about a file.
//
// The library is on a USB disk that sleeps, and drops its connection now and then. A folder
// that cannot be listed hides files that are there, and a file that cannot be opened has a
// length and tracks all the same. What is recorded after such a moment is never read again,
// so nothing is: the next scan asks once more.

// probeEmpty marks a file that was read and had no length in it, with the file's
// fingerprint: it is asked again when it changes, not at every scan.
const probeEmpty = "probe:empty"

func (f Found) fingerprint() string { return fmt.Sprintf("%d:%d", f.Size, f.Modified.Unix()) }

// runProbe asks ffprobe about one file, for twenty seconds at most. ErrOutOfReach is a file
// that cannot be read just now, a disk too slow to answer, or an ffprobe that does not run.
// Any other error is the file's own.
func runProbe(tool, path string, questions ...string) ([]byte, error) {
	return runProbeFor(20*time.Second, tool, path, questions...)
}

func runProbeFor(limit time.Duration, tool, path string, questions ...string) ([]byte, error) {
	ctx, cancel := context.WithTimeout(context.Background(), limit)
	defer cancel()
	args := append(append([]string{"-v", "quiet", "-print_format", "json"}, questions...), path)
	out, err := exec.CommandContext(ctx, tool, args...).Output()
	if err == nil {
		return out, nil
	}
	var refused *exec.ExitError
	if !errors.As(err, &refused) || refused.ExitCode() < 0 || !safefs.Readable(path) {
		return nil, media.ErrOutOfReach
	}
	return out, err
}

// passedOver says that the walk leaves a file out by rule: it is outside the library's
// folder, under a folder that holds no media, or too small to be a video.
func passedOver(root, path string) bool {
	within, err := filepath.Rel(root, path)
	if err != nil || within == ".." || strings.HasPrefix(within, "../") {
		return true
	}
	for _, folder := range strings.Split(filepath.Dir(within), "/") {
		if folder != "." && skipDir(folder) {
			return true
		}
	}
	info, err := os.Lstat(path)
	return err == nil && info.Size() > 0 && info.Size() < minimumMediaBytes
}
