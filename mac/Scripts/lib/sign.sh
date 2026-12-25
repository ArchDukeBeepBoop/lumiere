# Signs an assembled Lumiere.app. Shared by bundle.sh and install.sh, so the
# installed copy is never signed more loosely than the one that was checked.
#
#   sign_app <path/to/Lumiere.app>     expects ROOT
#
# The hardened runtime (--options runtime) is what stops another program
# running as this user from loading its own code into Lumiere, or into the
# server, and borrowing the folders macOS lets them read.
#
# Order matters. --deep signs code only where macOS keeps code, never
# Contents/Resources, so the server goes first, by a name that holds its Local
# Network permission across rebuilds. Then the vendored libraries, the tools it
# runs, the widget with its own sandbox, and the app over all of it.
sign_app() {
	local app="$1" identity="-"
	local widget="$app/Contents/PlugIns/LumiereWidgets.appex"
	# A named identity keeps permissions across rebuilds; ad-hoc changes each time.
	if security find-identity -v -p codesigning 2>/dev/null | grep "Lumiere Local Signing" > /dev/null; then
		identity="Lumiere Local Signing"
	fi
	echo "==> Signing ($identity)"
	codesign --force --options runtime --sign "$identity" --identifier com.lumiere.lumiered "$app/Contents/Resources/lumiered"
	codesign --force --deep --options runtime --sign "$identity" "$app"
	# Programs of their own, so each needs the libraries' exception itself. After
	# --deep, which signs them again without it.
	local tool
	for tool in "$app"/Contents/Helpers/*; do
		[ -f "$tool" ] || continue
		codesign --force --options runtime --sign "$identity" --entitlements "$ROOT/Resources/Lumiere.entitlements" "$tool"
	done
	if [ -d "$widget" ]; then
		codesign --force --options runtime --sign "$identity" --entitlements "$ROOT/Widget/Widget.entitlements" "$widget"
	fi
	codesign --force --options runtime --sign "$identity" --entitlements "$ROOT/Resources/Lumiere.entitlements" "$app"
}
