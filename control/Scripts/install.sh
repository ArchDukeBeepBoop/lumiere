#!/bin/bash
# Build a release bundle and put it in /Applications.
#
# /Applications rather than ~/Applications because SMAppService registers the
# app's own login item against the bundle's location, and an app that moves
# loses its approval — which reads as the checkbox silently switching itself off.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# --no-build installs what is already in build/ — ship-all builds first, while
# the server is still running, so the swap below is the only downtime.
if [ "${1:-}" != "--no-build" ]; then
	"$ROOT/Scripts/bundle.sh" release
fi

DEST="/Applications/LumiereControl.app"
echo "==> Installing to $DEST"
# Stop a running copy first: replacing the bundle under a live process leaves it
# running from a deleted inode, which then answers for a version that no longer
# exists on disk.
# Quit, don't kill. A quit runs applicationWillTerminate, which sends the
# server SIGTERM; pkill skipped that, leaving the old server running from a
# binary this script is about to delete — answering on 8098 as a version that
# no longer exists on disk. Then wait for the server itself to let go of the
# database and the port before anything is replaced (CLAUDE.md: quit before
# install). The kill is only a fallback for a controller that will not quit.
osascript -e 'tell application id "com.lumiere.control" to quit' 2>/dev/null || true
# Under launchd the server outlives the app, so it is asked to stop itself:
# SIGTERM through launchd, which the server answers by exiting 0 — and a job
# that exits 0 is left stopped, not restarted mid-install.
JOB="gui/$(id -u)/com.lumiere.lumiered"
# The SMAppService job of builds before 2026-11-16, on a Mac upgrading from one.
RETIRED="gui/$(id -u)/com.lumiere.server"
launchctl kill SIGTERM "$JOB" 2>/dev/null || true
launchctl kill SIGTERM "$RETIRED" 2>/dev/null || true
for _ in $(seq 1 30); do
	pgrep -f "LumiereControl.app/Contents/(MacOS/LumiereControl|Resources/lumiered)" >/dev/null || break
	sleep 0.5
done
pkill -f "LumiereControl.app/Contents/MacOS/LumiereControl" 2>/dev/null || true
pkill -TERM -f "LumiereControl.app/Contents/Resources/lumiered" 2>/dev/null || true
sleep 1
# Out of launchd while the program it names is replaced, so nothing can spawn a
# half-copied binary; the new app loads its agent file again the moment it
# opens, and the next login does if it is never opened. (The agent names the
# server by path, so an install cannot leave it unlaunchable — the SMAppService
# job it replaced was tied to one build's signature and failed with 78 after
# installs on 2026-11-09, 11-11 and 11-16. See ControlCore/ServerLaunchAgent.)
launchctl bootout "$JOB" 2>/dev/null || true
rm -rf "$DEST"
cp -R "$ROOT/build/LumiereControl.app" "$DEST"
echo "==> Installed. Open it from /Applications, or:"
echo "    open $DEST"
