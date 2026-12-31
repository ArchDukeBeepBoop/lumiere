import Foundation
import LumiereKit
import TestKit

/// The room's edges outside the window (2026-12-14). See `RoomExposure`.
@MainActor
func registerRoomExposureTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Nothing of the room outside the window") { t in
        t.test("regression: an opened file reaches macOS's Recent Items only outside the room, and only when remembered") {
            t.expect(RoomExposure.recordsRecentFile(remembers: true, inRoom: false, mayName: true))
            t.expect(!RoomExposure.recordsRecentFile(remembers: true, inRoom: true, mayName: true), "the room's files in the Dock's Recent Items")
            t.expect(!RoomExposure.recordsRecentFile(remembers: false, inRoom: false, mayName: true),
                     "Remember Recent Files off still filled macOS's list")
            let open = source("Sources/Lumiere/AppModel+Open.swift")
            guard let rule = open.range(of: "RoomExposure.recordsRecentFile("),
                  let note = open.range(of: "noteNewRecentDocumentURL(url)") else {
                t.expect(false, "the recent-files rule is gone"); return
            }
            t.expect(rule.lowerBound < note.lowerBound, "macOS was told before the rule was asked")
        }
        t.test("regression: every window in the room is kept out of capture, not only the first ones") {
            t.expect(RoomExposure.blocksCapture(inRoom: true, preference: true))
            t.expect(!RoomExposure.blocksCapture(inRoom: false, preference: true))
            t.expect(!RoomExposure.blocksCapture(inRoom: true, preference: false))
            let guards = source("Sources/Lumiere/AppModel+RoomGuards.swift")
            t.expect(guards.contains("NSWindow.didBecomeKeyNotification")
                     && guards.contains("NSWindow.didChangeOcclusionStateNotification"),
                     "a window opened after entering — the mini player, a reopened main window — was never covered")
            t.expect(guards.contains("RoomChrome.cover(window)"))
        }
        t.test("regression: the room closes when the Mac sleeps or locks") {
            t.expect(RoomExposure.closesOnLock(inRoom: true, preference: true))
            t.expect(!RoomExposure.closesOnLock(inRoom: true, preference: false), "a Settings choice")
            let guards = source("Sources/Lumiere/AppModel+RoomGuards.swift")
            for signal in ["NSWorkspace.willSleepNotification", "NSWorkspace.screensDidSleepNotification",
                           "com.apple.screenIsLocked"] {
                t.expect(guards.contains(signal), "\(signal) not watched")
            }
            t.expect(source("Sources/Lumiere/AppModel+Room.swift").contains("watchSleepAndLock()"), "never started")
            t.expect(RoomPreferences.sharedKeys.contains(Preference.roomClosesOnLock.name))
        }
    }
}
