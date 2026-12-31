#!/bin/bash
# Assemble the SwiftPM executable into a real Lumiere.app.
#
# This machine has Command Line Tools but no Xcode, so there is no xcodebuild to
# produce an app bundle. Everything xcodebuild would do — layout, Info.plist,
# dylib relocation, signing — happens here instead.
#
#   ./Scripts/bundle.sh            debug build
#   ./Scripts/bundle.sh release    optimised, with libmpv vendored into the bundle
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CONFIG="${1:-debug}"
APP="$ROOT/build/Lumiere.app"
# shellcheck source=lib/media.sh
. "$ROOT/Scripts/lib/media.sh"

cd "$ROOT"

# shellcheck source=lib/warnings.sh
. "$ROOT/Scripts/lib/warnings.sh"

echo "==> Building ($CONFIG)"
# Held to the same warning policy check.sh applies to the debug build. This is the
# build that becomes the installed app, and until now it was the only one nothing
# inspected. `LUMIERE_ALLOW_WARNINGS=1` is the escape hatch for a bisect or a
# throwaway bundle; it is not for shipping.
BUILD_LOG="$(swift build -c "$CONFIG" 2>&1)" || { echo "$BUILD_LOG"; exit 1; }
if ! check_build_warnings "$BUILD_LOG"; then
	[ "${LUMIERE_ALLOW_WARNINGS:-}" = "1" ] || exit 1
	echo "    continuing anyway because LUMIERE_ALLOW_WARNINGS=1" >&2
fi
BIN="$(swift build -c "$CONFIG" --show-bin-path)/Lumiere"

echo "==> Assembling $APP"
rm -rf "$APP"
mkdir -p "$APP/Contents/MacOS" "$APP/Contents/Resources"

cp "$BIN" "$APP/Contents/MacOS/Lumiere"
cp "$ROOT/Resources/Info.plist" "$APP/Contents/Info.plist"

# Lumiere Server, carried inside the app (it was LumiereControl's until
# 2026-11-23). Bundled rather than installed on PATH, so the app always runs
# the server it was built against. The launchd job's agent file points here;
# see Sources/Lumiere/Control/ServerAgent.swift.
SERVER_SRC="$ROOT/../server"
if [ ! -d "$SERVER_SRC" ]; then
	echo "    cannot find the server at $SERVER_SRC" >&2
	exit 1
fi
echo "==> Building the server"
# Both are told the same build, so Settings can say when the server running is an older one.
COMMIT="$(cd "$SERVER_SRC" && echo "$(git rev-parse --short HEAD)$(git diff --quiet || echo +)")"
BUILT="$(date +%Y-%m-%d)"
/usr/libexec/PlistBuddy -c "Add :LumiereBuilt string $BUILT" -c "Add :LumiereServerBuild string $COMMIT · $BUILT" "$APP/Contents/Info.plist"
(cd "$SERVER_SRC" && go build -ldflags "-X main.commit=$COMMIT -X main.built=$BUILT" -o "$APP/Contents/Resources/lumiered" ./cmd/lumiered)
# SMAppService finds an old registration through this plist, so it stays in
# the bundle for ServerAgent.retireOldRegistration. See the file's own note.
mkdir -p "$APP/Contents/Library/LaunchAgents"
cp "$ROOT/Resources/com.lumiere.server.plist" "$APP/Contents/Library/LaunchAgents/com.lumiere.server.plist"
printf 'APPL????' > "$APP/Contents/PkgInfo"

# The icon, drawn fresh every build — an app with no icon gets the blank-page
# placeholder, which looks broken rather than unfinished.
echo "==> Rendering the icon"
# From the artwork in Resources/AppIcon.png, every size drawn from the full
# picture. The Android apps' icons are made from the same one (their Scripts/icons.py).
ICONS="$ROOT/build/icons"
rm -rf "$ICONS" && mkdir -p "$ICONS"
swiftc -O -parse-as-library "$ROOT/Tools/RenderIcon.swift" -o "$ROOT/build/rendericon"
"$ROOT/build/rendericon" "$ICONS" "$ROOT/Resources/AppIcon.png"

SET="$ROOT/build/Lumiere.iconset"
rm -rf "$SET" && mkdir -p "$SET"
for pair in "16 16x16" "32 16x16@2x" "32 32x32" "64 32x32@2x" "128 128x128" \
            "256 128x128@2x" "256 256x256" "512 256x256@2x" "512 512x512" "1024 512x512@2x"; do
	set -- $pair
	cp "$ICONS/icon_$1.png" "$SET/icon_$2.png"
done
iconutil -c icns -o "$ROOT/Resources/Lumiere.icns" "$SET"

if [ -f "$ROOT/Resources/Lumiere.icns" ]; then
	cp "$ROOT/Resources/Lumiere.icns" "$APP/Contents/Resources/Lumiere.icns"
else
	echo "    warning: no Resources/Lumiere.icns — the icon render above failed" >&2
fi

# Subtitle fonts, vendored so a styled subtitle looks the same on any machine.
# libass resolves font names against the system, so an unbundled font silently
# falls back to a default and the whole point of choosing a style is lost.
if [ -d "$ROOT/Resources/Fonts" ]; then
	mkdir -p "$APP/Contents/Resources/Fonts"
	cp "$ROOT/Resources/Fonts/"* "$APP/Contents/Resources/Fonts/"
	echo "    fonts: $(ls -1 "$APP/Contents/Resources/Fonts/"*.[ot]tf | wc -l | tr -d " ") subtitle fonts"
fi

# SwiftPM emits resource bundles next to the binary; the app expects them inside
# Contents/Resources.
for bundle in "$(dirname "$BIN")"/*.bundle; do
	[ -e "$bundle" ] || continue
	cp -R "$bundle" "$APP/Contents/Resources/"
done

if [ "$CONFIG" = "release" ]; then
	echo "==> Vendoring libmpv from $MPV_PREFIX"
	mkdir -p "$APP/Contents/Frameworks"
	# Copy libmpv and every library it transitively needs, then rewrite the
	# install names so the app runs on any Mac.
	"$ROOT/Scripts/vendor-dylibs.sh" "$APP" "$MPV_PREFIX/lib/libmpv.dylib" \
		"$FFMPEG_PREFIX/bin/ffprobe" "$FFMPEG_PREFIX/bin/ffmpeg"
fi

# The Continue Watching widget, as an app extension. Compiled with swiftc
# rather than SwiftPM, which cannot produce an .appex. See Widget/.
echo "==> Widget"
APPEX="$APP/Contents/PlugIns/LumiereWidgets.appex"
mkdir -p "$APPEX/Contents/MacOS"
cp "$ROOT/Widget/Info.plist" "$APPEX/Contents/Info.plist"
swiftc -parse-as-library -O -target x86_64-apple-macos15.0 -application-extension \
	"$ROOT/Widget/LumiereWidget.swift" -o "$APPEX/Contents/MacOS/LumiereWidgets"

# shellcheck source=lib/sign.sh
. "$ROOT/Scripts/lib/sign.sh"
sign_app "$APP"

# A release must prove it launches. See verify-bundle.sh.
if [ "$CONFIG" = "release" ]; then
	"$ROOT/Scripts/dylib-lock.sh" check "$APP"
	"$ROOT/Scripts/verify-bundle.sh" "$APP"
fi

echo "==> Done: $APP"
du -sh "$APP" | awk '{print "    bundle size: " $1}'
