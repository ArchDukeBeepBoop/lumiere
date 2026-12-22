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
MPV_PREFIX="/usr/local/opt/mpv"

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
(cd "$SERVER_SRC" && go build -ldflags "-X main.commit=$(git rev-parse --short HEAD)$(git diff --quiet || echo +) -X main.built=$(date +%Y-%m-%d)" -o "$APP/Contents/Resources/lumiered" ./cmd/lumiered)
# SMAppService finds an old registration through this plist, so it stays in
# the bundle for ServerAgent.retireOldRegistration. See the file's own note.
mkdir -p "$APP/Contents/Library/LaunchAgents"
cp "$ROOT/Resources/com.lumiere.server.plist" "$APP/Contents/Library/LaunchAgents/com.lumiere.server.plist"
printf 'APPL????' > "$APP/Contents/PkgInfo"

# The icon, drawn fresh every build — an app with no icon gets the blank-page
# placeholder, which looks broken rather than unfinished.
echo "==> Rendering the icon"
# From the artwork in Resources/AppIcon.png, every size drawn from the full
# picture. LumiereControl and the Android icons come from their own artwork.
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
	echo "    fonts: $(ls -1 "$APP/Contents/Resources/Fonts" | wc -l | tr -d " ") subtitle fonts"
fi

# SwiftPM emits resource bundles next to the binary; the app expects them inside
# Contents/Resources.
for bundle in "$(dirname "$BIN")"/*.bundle; do
	[ -e "$bundle" ] || continue
	cp -R "$bundle" "$APP/Contents/Resources/"
done

if [ "$CONFIG" = "release" ]; then
	echo "==> Vendoring libmpv"
	mkdir -p "$APP/Contents/Frameworks"
	# Copy libmpv and every Homebrew dylib it transitively needs, then rewrite the
	# install names so the app runs on a Mac without Homebrew.
	"$ROOT/Scripts/vendor-dylibs.sh" "$APP" "$MPV_PREFIX/lib/libmpv.dylib"
fi

# The Continue Watching widget, as an app extension. Compiled with swiftc
# rather than SwiftPM, which cannot produce an .appex. See Widget/.
echo "==> Widget"
APPEX="$APP/Contents/PlugIns/LumiereWidgets.appex"
mkdir -p "$APPEX/Contents/MacOS"
cp "$ROOT/Widget/Info.plist" "$APPEX/Contents/Info.plist"
swiftc -parse-as-library -O -target x86_64-apple-macos15.0 -application-extension \
	"$ROOT/Widget/LumiereWidget.swift" -o "$APPEX/Contents/MacOS/LumiereWidgets"

# Ad-hoc signing (`--sign -`) derives the app's identity from the binary's own
# content hash, which changes on every rebuild — so macOS treats each build as a
# different app and any Keychain "Always Allow" grant is invalidated the moment the
# app is rebuilt. A named local identity keeps the signature constant across builds
# instead, so the grant actually holds. Falls back to ad-hoc if one has not been set
# up — see Scripts/make-signing-identity.sh.
SIGNING_IDENTITY="Lumiere Local Signing"
if security find-identity -v -p codesigning 2>/dev/null | grep -q "$SIGNING_IDENTITY"; then
	echo "==> Signing ($SIGNING_IDENTITY)"
	IDENTITY="$SIGNING_IDENTITY"
else
	echo "==> Signing (ad-hoc — run ./Scripts/make-signing-identity.sh for a stable identity)"
	IDENTITY="-"
fi
# Deep first, for the vendored dylibs; then the widget again with its sandbox
# entitlements, which --deep would have stripped; then the app shallow, to
# seal over the re-signed widget.
# The server first, by name. --deep signs code only where macOS keeps code
# (MacOS, Frameworks, PlugIns), never Contents/Resources, so lumiered shipped
# unsigned: macOS knew it only by its content hash, a new program after every
# rebuild, and its Local Network permission (without which the projector's and
# the phone's connections are refused) never carried over. A signed identifier
# holds the permission across rebuilds, as the app's own signature does.
codesign --force --sign "$IDENTITY" --identifier com.lumiere.lumiered "$APP/Contents/Resources/lumiered"
codesign --force --deep --sign "$IDENTITY" "$APP"
codesign --force --sign "$IDENTITY" --entitlements "$ROOT/Widget/Widget.entitlements" "$APPEX"
codesign --force --sign "$IDENTITY" "$APP"

# A release must prove it launches. See verify-bundle.sh.
if [ "$CONFIG" = "release" ]; then
	"$ROOT/Scripts/dylib-lock.sh" check "$APP"
	"$ROOT/Scripts/verify-bundle.sh" "$APP"
fi

echo "==> Done: $APP"
du -sh "$APP" | awk '{print "    bundle size: " $1}'
