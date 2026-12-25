import Foundation
import LumiereKit
import TestKit

/// The Music pages and what plays: the rules, and the wiring that broke.
@MainActor
func registerMusicListeningTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        let text = (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
        t.expect(!text.isEmpty, "\(path) moved, point this test at it")
        return text
    }

    t.suite("Music listening") { t in
        // regression: only a song left to its very end counted, so nine plays
        // were recorded in a library of 2,380 songs and the Top 10s ranked by size.
        t.test("regression: half a song counts as played, and a glance does not") {
            t.expect(MusicPlayRule.counts(heard: 100, duration: 200))
            t.expect(!MusicPlayRule.counts(heard: 99, duration: 200))
            t.expect(MusicPlayRule.counts(heard: 240, duration: 3600), "four minutes of a long one")
            t.expect(!MusicPlayRule.counts(heard: 0, duration: 0), "an unknown length is not a play")
        }
        // regression: nothing on screen emptied the queue, so the player could not be closed (2026-12-25).
        t.test("regression: the music player closes from the bar, the full view, the MiniPlayer and the menu") {
            for file in ["Music/MiniPlayerBar", "Music/FullscreenPlayerView", "Music/MusicMiniPlayer", "Menu/AppCommands"] {
                t.expect(source("Sources/Lumiere/\(file).swift").contains("app.closeMusic()"), "\(file) cannot close it")
            }
            t.expect(source("Sources/Lumiere/Music/MusicMiniPlayerView.swift").contains("action: onEnd"))
            let model = source("Sources/Lumiere/AppModel+Music.swift")
            let close = model.components(separatedBy: "func closeMusic()").last?.components(separatedBy: "\n    }").first ?? ""
            for step in ["isFullscreen = false", "music.clear()", "MusicMiniPlayer.shared.expand()", "removeObject(forKey: Self.queueKey)"] {
                t.expect(close.contains(step), "closing skips \(step)")
            }
        }
        t.test("loud songs come down to the target and quiet ones are left alone") {
            t.expect(abs(Loudness.gain(lufs: -8) - 0.501) < 0.01)
            t.expectEqual(Loudness.gain(lufs: -20), 1)
            t.expectEqual(Loudness.gain(lufs: nil), 1, "unmeasured is left alone")
        }
        t.test("a song's credit leads to its own artist") {
            t.expectEqual(MusicNames.lead("Gorillaz feat. De La Soul"), "Gorillaz")
            t.expectEqual(MusicNames.lead("SAINt JHN (ft. Someone)"), "SAINt JHN")
            t.expectEqual(MusicNames.lead("Daft Punk"), "Daft Punk", "ft inside a name is not a guest")
            t.expectEqual(MusicNames.lead("Swift Feather"), "Swift Feather")
        }
        t.test("a queue comes back where it stopped, without the songs since removed") {
            let memory = MusicQueueMemory(ids: ["a", "b", "c", "d"], index: 2, position: 61)
            let kept = memory?.restored(from: ["d", "c", "a"], id: { $0 })
            t.expectEqual(kept?.songs, ["a", "c", "d"])
            t.expectEqual(kept?.index, 1)
            t.expect(memory?.restored(from: ["a", "b"], id: { $0 }) == nil, "the song playing is gone")
            t.expect(MusicQueueMemory(ids: [], index: 0, position: 0) == nil)
            let long = MusicQueueMemory(ids: (0..<900).map(String.init), index: 899, position: 0)
            t.expectEqual(long?.ids.count, 200)
            t.expectEqual(long.map { $0.ids[$0.index] }, "899")
        }
        // regression: an artist has no children on the server, and their page
        // asked for some: every artist opened from the Top 10 was empty.
        t.test("regression: an artist's page asks for their work, not their children") {
            let page = source("Sources/Lumiere/Music/Pages/MusicArtistPage.swift")
            t.expect(page.contains("repository.artistAlbums("))
            t.expect(page.contains("repository.artistTracks("))
            t.expect(!page.contains("serverChildrenPage"))
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+Music.swift").contains(#"name: "ArtistIds""#))
        }
        // regression: Top 10 Artists stood over the Albums tab as well.
        t.test("regression: albums have a Top 10 of albums, artists one of artists") {
            t.expect(source("Sources/Lumiere/Library/ServerBrowserView+Content.swift").contains(
                "if scope == .albums { TopAlbumsRow(context: musicContext) } else { TopArtistsRow(context: musicContext) }"))
        }
        // regression: songs started in the room stayed in the bar and in
        // Control Center after leaving it.
        t.test("regression: the room's music stops before the mask comes off") {
            let room = source("Sources/Lumiere/AppModel+Room.swift")
            let leave = room.components(separatedBy: "func leaveRoom()").last ?? ""
            let stop = leave.range(of: "stopRoomMusic()"), unmask = leave.range(of: "inRoom = false")
            t.expect(stop != nil && unmask != nil && stop!.lowerBound < unmask!.lowerBound)
            t.expect(room.contains("music.beforeRoom = Set("))
            t.expect(source("Sources/Lumiere/AppModel+Music.swift").contains("guard !isShowingPrivateLibraries else { return }\n        guard Preference.musicRemembersQueue"))
            t.expect(source("Sources/Lumiere/Music/MusicNowPlaying.swift").contains("masked ? \"Lumiere\""))
        }
        // regression: glass bars, removed on the Director's word (2026-12-22).
        t.test("regression: no bar is see-through") {
            for path in ["Music/MiniPlayerBar", "Design/BatchSelection", "Shell/ConnectionBanner", "Detail/DetailFooter"] {
                let text = source("Sources/Lumiere/\(path).swift")
                t.expect(text.contains(".barSurface()"), path)
                t.expect(!text.contains("liquidGlass(") && !text.contains("Material"), path)
            }
            let sidebar = source("Sources/Lumiere/Shell/PillSidebar.swift")
            t.expect(sidebar.contains(".fill(Theme.Palette.chrome)") && !sidebar.contains("Material"))
            t.expect(source("Sources/Lumiere/Design/BarSurface.swift").contains("background(Theme.Palette.chrome)"))
        }
    }
}
