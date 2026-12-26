import Foundation
import TestKit
import LumiereKit

/// Opening the server's file directly rather than streaming it.
@MainActor
func registerDiskPlaybackTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    // regression: the disk was asleep at nearly every start, up to half a minute away (2026-12-25).
    await t.suite("The library's disk is awake before a film is chosen") { t in
        t.test("only while Lumiere is in use, or something is open in the player") {
            func wanted(_ enabled: Bool = true, active: Bool = true, playing: Bool = false, idle: TimeInterval = 5) -> Bool {
                DiskAwake.isWanted(enabled: enabled, isActive: active, isPlaying: playing, idle: idle)
            }
            t.expect(wanted())
            t.expect(!wanted(active: false), "another app in front lets it rest")
            t.expect(!wanted(idle: 3600), "nobody at the Mac lets it rest")
            t.expect(wanted(active: false, playing: true, idle: 3600), "a paused film keeps it")
            t.expect(!wanted(false, playing: true), "the setting turns it off")
            t.expect(DiskAwake.interval < .seconds(600), "inside macOS's ten minutes")
        }
        t.test("one file for each external disk, and none on this Mac's own") {
            t.expectEqual(DiskAwake.onePerVolume(["/Volumes/A/1", "/Users/x/2", "/Volumes/A/3", "/Volumes/B/4"]),
                          ["/Volumes/A/1", "/Volumes/B/4"])
        }
        await t.test("a file that is gone is passed over, and the player's question gets its answer") {
            t.expect(await DiskAwake.touch(["/Volumes/not-here/a", #filePath]) < 5)
            t.expect(await DiskPlayback.file(path: #filePath, directPlay: true, enabled: true) != nil)
            t.expect(await DiskPlayback.file(path: "/Volumes/not-here/a", directPlay: true, enabled: true) == nil)
        }
        t.test("it starts with the app, and the player never asks the disk on the main thread") {
            t.expect(source("Sources/Lumiere/AppModel+Launch.swift").contains("DiskKeeper.shared.start(self)"))
            t.expect(!source("Sources/Lumiere/Player/PlayerModel+StreamURL.swift").contains("DiskPlayback.fileURL("))
            t.expect(Preference.keepsDiskAwake.defaultValue)
            t.expect(source("Sources/Lumiere/Settings/SettingsView+Playback.swift").contains("DiskAwakeToggle()"))
        }
    }

    t.suite("Disk playback") { t in

        t.test("a readable direct-play file is opened from disk") {
            let url = DiskPlayback.fileURL(
                path: "/Volumes/M/film.mkv", directPlay: true, enabled: true, isReadable: { _ in true }
            )
            t.expectEqual(url?.path, "/Volumes/M/film.mkv")
            t.expect(url?.isFileURL == true)
        }

        t.test("a remux or transcode always streams") {
            t.expectEqual(DiskPlayback.fileURL(
                path: "/Volumes/M/film.mkv", directPlay: false, enabled: true, isReadable: { _ in true }
            ), nil)
        }

        t.test("an unreadable or missing path streams") {
            t.expectEqual(DiskPlayback.fileURL(
                path: "/Volumes/Gone/film.mkv", directPlay: true, enabled: true, isReadable: { _ in false }
            ), nil)
            t.expectEqual(DiskPlayback.fileURL(
                path: nil, directPlay: true, enabled: true, isReadable: { _ in true }
            ), nil)
            t.expectEqual(DiskPlayback.fileURL(
                path: "", directPlay: true, enabled: true, isReadable: { _ in true }
            ), nil)
        }

        t.test("the preference turns it off") {
            t.expectEqual(DiskPlayback.fileURL(
                path: "/Volumes/M/film.mkv", directPlay: true, enabled: false, isReadable: { _ in true }
            ), nil)
        }
    }
}
