#!/bin/bash
# Builds mpv, ffmpeg, ffprobe and the few libraries they need from their own
# projects' sources (sources.txt), into ~/.lumiere/media/current. Homebrew has
# no more Intel builds, so this is where the media libraries' fixes come from.
#
#   ./Scripts/media/build.sh           what sources.txt says, downloading what is missing
#   ./Scripts/media/build.sh --check   only say whether the current build matches it
#
# Out of the project because some of these builds break on the space in its path.
# "current" is swapped only after the new build has passed its own checks.
#
# Left out on purpose, against Homebrew's 56 libraries: scripting (Lua,
# JavaScript), disc menus, archives, X11, Vulkan, and the x264 and x265 encoders.
# Lumiere uses none of them, and each one reads files from strangers.
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BASE="${LUMIERE_MEDIA:-$HOME/.lumiere/media}"
ID="$(cat "$HERE/sources.txt" "$HERE/build.sh" | shasum -a 256 | cut -c1-12)"
if [ "$(cat "$BASE/current/id" 2>/dev/null)" = "$ID" ]; then echo "==> Media libraries are up to date ($ID)"; exit 0; fi
if [ "${1:-}" = "--check" ]; then echo "==> Media libraries do not match sources.txt: run Scripts/media/build.sh"; exit 1; fi

# LUMIERE_MEDIA_INTO: a stopped build to go on with, when only a later step changed.
PREFIX="${LUMIERE_MEDIA_INTO:-$BASE/builds/$ID}"
SRC="$BASE/work"
LOGS="$BASE/logs"
rm -rf "$SRC"
mkdir -p "$BASE/downloads" "$PREFIX/done" "$PREFIX/lib/pkgconfig" "$PREFIX/include" "$SRC" "$LOGS"

echo "==> Sources"
while read -r name version sum url; do
	case "$name" in ""|\#*) continue ;; esac
	file="$BASE/downloads/$name-$version.tar.${url##*.}"
	[ -f "$file" ] || { curl -fsSL --proto '=https' --retry 2 -m 300 -o "$file.part" "$url" && mv "$file.part" "$file"; }
	if [ "$(shasum -a 256 "$file" | cut -d' ' -f1)" != "$sum" ]; then
		rm -f "$file"; echo "    ✗ $name $version does not match its checksum; not used" >&2; exit 1
	fi
	mkdir -p "$SRC/$name"
	tar xf "$file" -C "$SRC/$name" --strip-components 1
	echo "    $name $version"
done < "$HERE/sources.txt"

# Only this folder and the system are visible, so nothing of Homebrew's is
# found by accident. Its cmake, meson, ninja and nasm still do the building.
export MACOSX_DEPLOYMENT_TARGET=15.0
SDK="$(xcrun --show-sdk-path)"; export SDKROOT="$SDK"
export PKG_CONFIG_LIBDIR="$PREFIX/lib/pkgconfig" PKG_CONFIG_PATH=
export CC=clang CXX=clang++ OBJC=clang
HARDEN="-O2 -fstack-protector-strong -D_FORTIFY_SOURCE=2"
export CFLAGS="-isysroot $SDK -I$PREFIX/include $HARDEN" CXXFLAGS="-isysroot $SDK -I$PREFIX/include $HARDEN"
export OBJCFLAGS="$CFLAGS" LDFLAGS="-isysroot $SDK -L$PREFIX/lib -Wl,-headerpad_max_install_names"
JOBS=4

# run <name> <function>: quiet unless it fails, and not done twice, so a build
# that stopped goes on from there. In the background because bash ignores
# set -e in anything whose result is tested directly.
run() {
	local name="$1" code=0; shift
	if [ -f "$PREFIX/done/$name" ]; then echo "    ✓ $name (already built)"; return 0; fi
	(set -e; cd "$SRC/$name"; "$@") > "$LOGS/$name.log" 2>&1 & wait $! || code=$?
	if [ $code = 0 ]; then touch "$PREFIX/done/$name"; echo "    ✓ $name"; else
		echo "    ✗ $name: $LOGS/$name.log" >&2; tail -25 "$LOGS/$name.log" >&2; return 1; fi
}
with_meson() {
	meson setup out --prefix="$PREFIX" --libdir=lib --buildtype=release --default-library=shared --wrap-mode=nofallback "$@"
	nice ninja -C out -j $JOBS
	ninja -C out install
}
with_configure() {
	./configure --prefix="$PREFIX" --enable-shared --disable-static "$@"
	nice make -j $JOBS
	make install
}
build_uchardet() {
	cmake -S . -B out -DCMAKE_INSTALL_PREFIX="$PREFIX" -DCMAKE_INSTALL_LIBDIR=lib -DCMAKE_INSTALL_NAME_DIR="$PREFIX/lib" \
		-DCMAKE_BUILD_TYPE=Release -DBUILD_BINARY=OFF -DBUILD_STATIC=OFF -DCMAKE_POLICY_VERSION_MINIMUM=3.5
	nice cmake --build out -j $JOBS
	cmake --install out
}
build_libplacebo() {
	# Vulkan's headers only: the stand-ins for "no Vulkan" need its types.
	local part
	for part in jinja2:jinja markupsafe:markupsafe fast_float:fast_float vulkan-headers:Vulkan-Headers; do
		rm -rf "3rdparty/${part#*:}"; cp -R "$SRC/${part%:*}" "3rdparty/${part#*:}"
	done
	with_meson -Dvulkan=disabled -Dopengl=disabled -Dshaderc=disabled -Dglslang=disabled -Dlcms=enabled \
		-Ddovi=enabled -Dlibdovi=disabled -Dunwind=disabled -Dxxhash=disabled -Ddemos=false
}
build_ffmpeg() {
	# TLS is macOS's own, so its fixes come with macOS and not with Lumiere.
	./configure --prefix="$PREFIX" --cc=clang --enable-shared --disable-static --enable-gpl --disable-autodetect \
		--enable-zlib --enable-bzlib --enable-iconv --enable-securetransport --enable-videotoolbox --enable-audiotoolbox \
		--enable-libdav1d --disable-avdevice --disable-ffplay --disable-doc --disable-debug \
		--extra-cflags="$CFLAGS" --extra-ldflags="$LDFLAGS" --extra-libs=-liconv
	nice make -j 8
	make install
}
build_mpv() {
	# mpv 0.42 uses its Metal layer from the window code but builds it only with
	# Vulkan. The two files go in without it; a changed meson.build stops here.
	grep -q "^    swift_sources += files('osdep/mac/application.swift'," meson.build
	sed -i '' "s|files('osdep/mac/application.swift',|files('video/out/mac_common.swift', 'video/out/mac/metal_layer.swift', 'osdep/mac/application.swift',|" meson.build
	with_meson -Dbuild-date=false -Dlibmpv=true -Dcplayer=false -Dlcms2=enabled -Duchardet=enabled -Dgl=enabled -Dplain-gl=enabled \
		-Dvideotoolbox-gl=enabled -Dcoreaudio=enabled -Davfoundation=enabled -Diconv=enabled -Dzlib=enabled \
		-Dlua=disabled -Djavascript=disabled -Dvulkan=disabled -Dlibarchive=disabled -Dlibbluray=disabled \
		-Dcdda=disabled -Ddvdnav=disabled -Ddvda=disabled -Dlibcurl=disabled -Dlibavdevice=disabled -Drubberband=disabled \
		-Dvapoursynth=disabled -Dzimg=disabled -Djpeg=disabled -Dx11=disabled -Dcplugins=disabled -Dswift-build=enabled \
		-Dsubrandr=disabled -Dmanpage-build=disabled -Dx11-clipboard=disabled
}

echo "==> Building (logs in $LOGS)"
# Two that do not wait on each other at a time: this Mac is also in use.
together() { local pid failed=0; for pid in "$@"; do wait "$pid" || failed=1; done; [ $failed = 0 ]; }
run dav1d with_meson -Denable_tests=false -Denable_tools=false & A=$!
(run freetype with_configure --without-harfbuzz --without-png --without-brotli --without-bzip2; run fribidi with_configure) & B=$!
together $A $B
(run lcms2 with_configure --without-jpeg --without-tiff; run uchardet build_uchardet; run libunibreak with_configure) & A=$!
run harfbuzz with_meson -Dauto_features=disabled -Dfreetype=enabled -Dcoretext=enabled -Dtests=disabled -Ddocs=disabled -Dutilities=disabled \
	-Dgpu=disabled -Draster=disabled -Dvector=disabled -Dsubset=disabled & B=$!
together $A $B
run libass with_configure --disable-fontconfig --enable-coretext & A=$!
run libplacebo build_libplacebo & B=$!
together $A $B
run ffmpeg build_ffmpeg
run mpv build_mpv

echo "==> Checking it"
FAILED=0
for file in "$PREFIX"/lib/*.dylib "$PREFIX/bin/ffmpeg" "$PREFIX/bin/ffprobe"; do
	[ -L "$file" ] && continue
	stray="$(otool -L "$file" | tail -n +2 | awk '{print $1}' | grep -vE "^($PREFIX/|/usr/lib/|/System/|@rpath/)" || true)"
	[ -z "$stray" ] || { echo "    ✗ $(basename "$file") reaches outside: $stray" >&2; FAILED=1; }
done
"$PREFIX/bin/ffprobe" -version > /dev/null || FAILED=1
[ -f "$PREFIX/lib/libmpv.dylib" ] || FAILED=1
for need in "decoders:libdav1d" "decoders:hevc" "encoders:aac" "encoders:mjpeg" "filters:ebur128" "filters:bwdif" "filters:earwax" "protocols:https"; do
	"$PREFIX/bin/ffmpeg" -hide_banner "-${need%%:*}" 2>/dev/null | grep -w "${need#*:}" > /dev/null || { echo "    ✗ ffmpeg has no ${need#*:}" >&2; FAILED=1; }
done
[ $FAILED = 0 ] || { echo "==> Not used; the build before it stays" >&2; exit 1; }

echo "$ID" > "$PREFIX/id"
grep -v '^#' "$HERE/sources.txt" | awk 'NF { print $1, $2 }' > "$PREFIX/versions.txt"
ln -sfn "$PREFIX" "$BASE/current"
rm -rf "$SRC"
echo "==> Media libraries built: $(find "$PREFIX/lib" -name '*.dylib' -type f | wc -l | tr -d ' ') libraries in $BASE/current"
