import AVFoundation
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
        // regression: a film started over music took over the music's hold, and the screen went dark.
        t.test("regression: a film over music keeps the screen on") {
            let play = source("Sources/Lumiere/AppModel+Playback.swift")
            t.expect(play.contains("playbackActivity == nil || playbackKeepsScreen != keepsScreen"))
        }
        // regression: macOS goes past a song that will not load without a word. The bar was then one
        // title behind, and with the server away the music "played" in silence and held back the sync.
        t.test("regression: the queue follows the song the player has, past one that will not load") {
            let queue = ["a", "broken", "b", "a"]
            t.expectEqual(QueuePlace.moved(to: "b", in: queue, from: 1), 2)
            t.expectEqual(QueuePlace.moved(to: "a", in: queue, from: 2), 3, "the one ahead, not the first of that name")
            t.expect(QueuePlace.moved(to: "b", in: queue, from: 2) == nil, "there already")
            t.expect(QueuePlace.moved(to: "gone", in: queue, from: 0) == nil)
            t.expect(QueuePlace.moved(to: "a", in: [], from: 0) == nil)
            let engine = source("Sources/Lumiere/Music/MusicPlayerModel+Engine.swift")
            for step in ["player.publisher(for: \\.currentItem)", "QueuePlace.moved(to: song", "return ranDry()",
                         "song == self.current?.id"] {
                t.expect(engine.contains(step), step)
            }
            t.expect(source("Sources/Lumiere/AppModel+Music.swift").contains("music.onTrouble = "), "and it is said on screen")
        }
        // regression: a song whose data ran out for a moment (a disk waking, the server starting
        // again) stopped for good, and the bar went on saying it played. Films had it too.
        t.test("regression: what runs out of data waits for more, and goes on by itself") {
            let player = AVPlayer()
            player.automaticallyWaitsToMinimizeStalling = false
            player.waitForData(movedFrom: nil, to: 1200)
            player.waitForData(movedFrom: 0, to: 1200)
            t.expect(!player.automaticallyWaitsToMinimizeStalling, "landing where it was left is not playing yet")
            player.waitForData(movedFrom: 1200, to: 1200.25)
            t.expect(player.automaticallyWaitsToMinimizeStalling, "once it moves, a gap is waited out")
            let music = source("Sources/Lumiere/Music/MusicPlayerModel+Listening.swift")
            let film = source("Sources/LumierePlayer/AVPlayerEngine.swift")
            t.expect(music.contains("player?.waitForData(movedFrom: lastTick, to: seconds)"))
            t.expect(film.contains("self.player.waitForData(movedFrom: self.lastTick, to: seconds)"))
            for (name, text) in [("music", source("Sources/Lumiere/Music/MusicPlayerModel+Engine.swift")), ("film", film)] {
                t.expect(text.contains("player.automaticallyWaitsToMinimizeStalling = false"), "each new \(name) begins at once")
            }
        }
        // regression: with the server gone partway through a song, the bar said it played for as long
        // as anyone looked, nothing was said, and the sync was held back.
        t.test("regression: a song that stands still is said, and paused after two minutes") {
            var song = StuckSong()
            t.expect((0..<200).allSatisfy { song.look(at: Double($0) * 2) == nil }, "a song that moves is left alone")
            var steps: [Int: StuckSong.Step] = [:]
            for look in 1...100 { if let step = song.look(at: 398) { steps[look] = step } }
            t.expectEqual(steps, [4: .say, 60: .pause])
            t.expectEqual(StuckSong.interval * 60, 120, "two minutes, as it says")
            song = StuckSong()
            for look in 0..<3 { t.expect(song.look(at: 7) == nil, "look \(look)") }
            t.expect(song.look(at: 8) == nil && song.look(at: 8) == nil, "moving on starts the count again")
            t.expect(source("Sources/Lumiere/Music/MusicPlayerModel.swift").contains("            watchForSilence()"))
            let stop = source("Sources/Lumiere/Music/MusicPlayerModel+Listening.swift")
                .components(separatedBy: "private func stopWaiting()").last?.components(separatedBy: "\n    }").first ?? ""
            for step in ["pause()", "teardown()", "seek(to: place)", "onTrouble?("] { t.expect(stop.contains(step), step) }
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
