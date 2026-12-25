# Where mpv, ffmpeg and ffprobe come from: Lumiere's own build
# (Scripts/media/build.sh), or Homebrew's on a Mac that has not made one.
# Package.swift chooses the same way.
MEDIA="$HOME/.lumiere/media/current"
if [ -f "$MEDIA/lib/libmpv.dylib" ]; then
	MPV_PREFIX="$MEDIA"; FFMPEG_PREFIX="$MEDIA"
else
	MPV_PREFIX="$(brew --prefix)/opt/mpv"; FFMPEG_PREFIX="$(brew --prefix)/opt/ffmpeg"
fi
