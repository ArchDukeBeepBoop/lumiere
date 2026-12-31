import Foundation
import TestKit
import LumiereKit

/// Scrubbing previews are gone, on the server and here.
@MainActor
func registerNoTrickplayTests(_ t: TestRunner) {
    t.suite("No scrubbing previews") { t in
        t.test("regression: the server's settings decode without the preview and quiet-hour fields") {
            // The server stopped sending them when previews were removed. The
            // struct required them, so Settings › Server would have gone blank.
            let json = #"{"WatchedPercent":90,"ResumeWeeks":0,"ScanEveryHours":6,"AutoCollections":true}"#
            let schedule = try JSONDecoder().decode(ServerSchedule.self, from: Data(json.utf8))
            t.expectEqual(schedule.scanEveryHours, 6)
        }
        t.test("regression: nothing sent back to the server mentions previews or quiet hours") {
            let json = #"{"WatchedPercent":90,"ResumeWeeks":0,"ScanEveryHours":6}"#
            let schedule = try JSONDecoder().decode(ServerSchedule.self, from: Data(json.utf8))
            let sent = String(decoding: try JSONEncoder().encode(schedule), as: UTF8.self).lowercased()
            for word in ["preview", "quiet", "trickplay"] {
                t.expect(!sent.contains(word), "the settings still send \(word)")
            }
        }
        t.test("drive resting: off unless the server says otherwise, and sent back as set") {
            let json = #"{"WatchedPercent":90,"ResumeWeeks":0,"ScanEveryHours":6}"#
            var schedule = try JSONDecoder().decode(ServerSchedule.self, from: Data(json.utf8))
            t.expectNil(schedule.alwaysWorks)
            schedule.alwaysWorks = true
            let sent = String(decoding: try JSONEncoder().encode(schedule), as: UTF8.self)
            t.expect(sent.contains(#""AlwaysWorks":true"#), "the setting is not sent: \(sent)")
        }
        t.test("regression: Settings does not offer a folder for previews") {
            let file = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
                .appendingPathComponent("Sources/Lumiere/Control/MacServerPage.swift")
            let text = try String(contentsOf: file, encoding: .utf8)
            t.expect(text.contains("\"Choose where the server keeps its pictures.\""))
            t.expect(!text.contains("preview"))
        }
        t.test("the app asks for the server that takes a frame on request") {
            // Use Frame from File needs level 8's route; an older server is told
            // so rather than failing a menu item silently.
            t.expect(ServerCompatibility.requiredLevel >= 8)  // 9 since the drive could rest
        }
    }
}
