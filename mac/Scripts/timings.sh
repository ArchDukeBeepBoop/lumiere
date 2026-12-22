#!/bin/bash
# How fast the home screen has been, read from the app's log — no need to
# open the app. See Diagnostics.swift for where the log lives.
#
#   ./Scripts/timings.sh [days]     default: everything in the log
set -euo pipefail
LOG="$HOME/Library/Application Support/Lumiere/logs/lumiere.log"
# Until 2026-11-16 it lived in ~/Library/Logs, which cleaners empty; the app moves
# it across the next time it runs.
[ -f "$LOG" ] || LOG="$HOME/Library/Logs/Lumiere/lumiere.log"
# No log is not no slowness: it says nothing either way.
[ -f "$LOG" ] || { echo "No log found — home speed unknown until Lumiere runs again."; exit 0; }
SINCE=""
if [ -n "${1:-}" ]; then
    # Local time, as the log writes it since 2026-12-01 (it was UTC).
    SINCE=$(date -v-"${1}"d +%Y-%m-%dT%H:%M:%S)
fi
{ [ -f "$LOG.1" ] && cat "$LOG.1"; cat "$LOG"; } | python3 -c '
import re, sys
since = sys.argv[1]
home, card, reasons = [], [], {}
for line in sys.stdin:
    stamp = line.split(" ", 1)[0]
    if since and stamp < since:
        continue
    m = re.search(r"\[home\] (.+?) — .* in ([0-9.]+)s", line)
    if m:
        home.append(float(m.group(2)))
        reasons.setdefault(m.group(1), []).append(float(m.group(2)))
    m = re.search(r"\[home\] card updated ([0-9]+) ms", line)
    if m:
        card.append(float(m.group(1)))
def summary(name, xs, unit):
    if not xs:
        print(f"{name}: none recorded"); return
    xs = sorted(xs)
    pick = lambda q: xs[min(len(xs) - 1, int(q * len(xs)))]
    print(f"{name}: {len(xs)} — median {pick(.5):.2f}{unit}, 90th {pick(.9):.2f}{unit}, worst {xs[-1]:.2f}{unit}")
summary("Home rebuilds", home, " s")
summary("Ticked card to screen", card, " ms")
if reasons:
    print("Slowest causes (median):")
    for reason, xs in sorted(reasons.items(), key=lambda r: -sorted(r[1])[len(r[1]) // 2])[:5]:
        xs = sorted(xs)
        print(f"  {xs[len(xs) // 2]:.2f} s  {reason}  ({len(xs)}×)")
' "$SINCE"
