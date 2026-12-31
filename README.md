# Lumiere

**Your films, shows, anime and music — from your own disks, on your Mac, phone and TV.**

Lumiere is a local-first media server with native apps, designed to feel like
Apple TV: a floating sidebar, full-bleed spotlights, Up Next, a calm
player, and nothing between you and your files. No accounts in the
cloud, no tracking, no subscriptions. It runs on one Mac and serves your home
network.

| Folder | What it is | Built with |
|---|---|---|
| [`server/`](server) | The media server: scans your folders, reads every file with ffprobe, fetches posters and details, streams to the apps | Go, SQLite |
| [`control/`](control) | The earlier menu-bar app for the server. The Mac app now does its job | Swift, AppKit |
| [`mac/`](mac) | The Mac app | Swift, SwiftUI, libmpv |
| [`android/`](android) | The phone and Android TV / projector app | Kotlin, Jetpack Compose, Media3 |

## Highlights

- **Guided first run.** Create your account, add libraries and the folders that feed them, choose your rooms, add a movie-database key, make a few choices. Every step is also in Settings › Your Setup, which lists your libraries, their folders, and every setting you have changed.
- **Libraries the way you keep them.** Films, TV & anime, music (with synced lyrics), home videos, or plain folders. Several folders can feed one library.
- **Two rooms.** A Main Room, and a Private Room for libraries you'd rather keep to yourself — off Home, search and Continue Watching until you open it, with Touch ID, blurred covers and its own settings.
- **Find the best thing to watch.** Every library filters by genre, tag, studio, year, season, format, status, language and more, and sorts by what is trending, popular this month, this year or overall, and best rated. Ratings are on the posters.
- **A card for every library.** On Home, films are tickets, anime are manga volumes, series are video tapes and collections are box sets. Pick each library's card in Settings, or keep posters.
- **Folders worth browsing.** Folder view shows what is in each folder and fills the page. Move To files a video in one click, and moves made in Finder are followed.
- **On This Computer.** A file browser for the videos already on your Mac and its drives: length, quality and size in a list, and a preview pane with stills from the file you pick, its audio and subtitle languages, and resume.
- **Collections that make themselves.** Film series are gathered into collections room by room, with posters and overviews; identify, scan or discover more by hand.
- **Theme collections.** Immortality, Time Loops, Cop Dramas and more, built from the movie database's keywords with designed posters and backdrops — and your own themes from any keywords.
- **A player worth using.** Direct play whenever possible (AVPlayer or libmpv), an Apple TV–style audio and subtitles menu, chapters, skip intro and recap, Up Next at the credits, dialogue enhancement, picture in picture, and subtitle search with automatic sync.
- **Queues and playlists.** Play Next and Add to Queue from any title; save a queue as a playlist the phone and TV can play too.
- **At home on macOS.** Control Center's Now Playing and the media keys, Continue Watching on the Dock menu and in a desktop widget.
- **Downloads for the road.** Pack for a Trip fills the hours you have, and a show can keep its next episodes ready by itself.
- **Carry on elsewhere.** Stop on one device and go on from the same second on another.
- **Settings you can find your way in.** Search them, undo a change, and let the seldom-used ones fold away. Library Health says what is wrong in a sentence and mends what it can.
- **Live everywhere.** A change feed keeps every device current within a second; watched state and favourites made offline are delivered later.

## Getting started

1. **Build the media libraries** (cmake, meson, ninja, nasm and pkg-config). This downloads mpv, FFmpeg and what they need from their own projects, checks each against its checksum, and builds them into `~/.lumiere/media`:
   ```bash
   ./mac/Scripts/media/build.sh
   ```
   With Homebrew's `mpv` and `ffmpeg` installed you can skip this; Homebrew has no newer builds for Intel Macs.
2. **Build and start the server** (Go 1.27+; it finds the `ffmpeg` and `ffprobe` built above):
   ```bash
   cd server && go build -o lumiered ./cmd/lumiered && ./lumiered
   ```
   It listens on `127.0.0.1:8098` and keeps its database in `~/Library/Application Support/LumiereServer`. You can also skip this step: the installed Mac app carries the server and starts it at login.
3. **Build the Mac app** (Command Line Tools):
   ```bash
   cd mac && ./Scripts/install.sh
   ```
4. **Open Lumiere.** It finds the server, asks you to create your account, and walks you through adding your libraries.
5. **Phone and TV:** in the Mac app, turn on Settings › Server › Server Schedule › *Share on my home network*, then build the Android app (`cd android && ./gradlew assembleRelease`) and install it. It finds the server on your Wi-Fi, and the same guide runs there.

### Posters and details

Lumiere looks titles up on [The Movie Database](https://www.themoviedb.org). Make a free account, request an API key, and paste the *API Read Access Token* into the setup guide (or Settings). The key is kept on your server only. Without one, everything still works: titles come from filenames and pictures from the videos themselves.

Subtitle search uses [OpenSubtitles](https://www.opensubtitles.com) with your own key, set in Settings › Playback.

## Development

Each folder has its own check script, and all must be green before a commit:

```bash
(cd server && go vet ./... && go test ./...)
(cd mac && ./Scripts/check.sh)
(cd control && ./Scripts/check.sh)
(cd android && ./gradlew testDebugUnitTest)
```

`mac/Scripts/ship-all.sh` runs every check, builds both Mac apps, and installs them. Source files are kept under 300 lines.

## Notes

- Lumiere's server speaks a Jellyfin-compatible subset of routes so the apps share one vocabulary, but it is its own server and does not need Jellyfin.
- Subtitle fonts: Lumiere ships with Asap Condensed (SIL Open Font License). Add your own in Settings › Playback › Subtitle Fonts.
- Lumiere does not include, link to or help find any media. Use it with files you have the right to watch.

## License

[GNU General Public License v3.0](LICENSE). Lumiere bundles libmpv (LGPL/GPL) in release builds of the Mac app.
