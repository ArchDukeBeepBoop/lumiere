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
            func wanted(_ enabled: Bool = true, behind: Bool = true, active: Bool = true, window: Bool = true,
                        playing: Bool = false, idle: TimeInterval = 5) -> Bool {
                DiskAwake.isWanted(enabled: enabled, behind: behind, isActive: active, hasWindow: window,
                                   isPlaying: playing, idle: idle)
            }
            t.expect(wanted())
            // regression: a film opened from behind a browser took 41 s to start (2026-12-27).
            t.expect(wanted(active: false), "another app in front does not put it to sleep")
            t.expect(!wanted(behind: false, active: false), "unless Settings says so")
            t.expect(!wanted(active: false, window: false), "the menu bar icon alone lets it rest")
            t.expect(!wanted(idle: 3600), "nobody at the Mac lets it rest")
            t.expect(!wanted(active: false, idle: 3600), "nor behind another app")
            t.expect(wanted(active: false, playing: true, idle: 3600), "a paused film keeps it")
            t.expect(!wanted(false, playing: true), "the setting turns it off")
            t.expect(DiskAwake.interval < 600, "inside macOS's ten minutes")
        }
        t.test("read at once when someone is back, then every few minutes, not at every change of app") {
            var rhythm = DiskAwake.Rhythm()
            let start = Date(timeIntervalSince1970: 1_000_000)
            func reads(_ wanted: Bool, after seconds: TimeInterval) -> Bool {
                rhythm.reads(wanted: wanted, now: start.addingTimeInterval(seconds))
            }
            t.expect(reads(true, after: 0), "at launch")
            t.expect(!reads(true, after: 20))
            t.expect(!reads(true, after: 239))
            t.expect(reads(true, after: 240))
            t.expect(!reads(false, after: 250), "left")
            t.expect(!reads(true, after: 260), "back within the minute")
            t.expect(!reads(false, after: 270))
            t.expect(reads(true, after: 5000), "back after a while: at once")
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
            t.expect(Preference.keepsDiskAwake.defaultValue && Preference.keepsDiskAwakeBehind.defaultValue)
            let keeper = source("Sources/Lumiere/DiskKeeper.swift")
            t.expect(keeper.contains("kIOPMAssertPreventDiskIdle") && keeper.contains("IOPMAssertionRelease(id)"),
                     "macOS's timer is held, and let go")
            t.expect(SettingsBook.setting(Preference.keepsDiskAwake.name) != nil)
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
