import Foundation
import TestKit
import LumiereKit

@MainActor
func registerStallTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Stalls") { t in
        t.test("a wait of half a second is logged, with how much of it was work") {
            var meter = StallMeter()
            meter.wakes(clock: 10, work: 2)
            t.expectEqual(meter.rests(clock: 10.4, work: 2.4), nil, "a slow frame is not a stall")
            meter.wakes(clock: 20, work: 3)
            t.expectEqual(meter.rests(clock: 21.25, work: 3.1),
                          "[stall] the window did not answer for 1.25s, 0.10s of it working")
            t.expectEqual(meter.rests(clock: 90, work: 4), nil, "waiting for a click is not a stall")
        }
        t.test("a menu's own loop does not count as a stall") {
            var meter = StallMeter()
            meter.wakes(clock: 0, work: 0)                                 // the click
            t.expectEqual(meter.rests(clock: 0.01, work: 0.01), nil)       // the menu waits
            meter.wakes(clock: 30, work: 0.02)                             // an item is chosen
            t.expectEqual(meter.rests(clock: 30.02, work: 0.03), nil)
        }
        t.test("it watches from launch, in every mode, and the report counts it") {
            t.expect(source("Sources/Lumiere/LumiereApp.swift").contains("StallWatch.start()"))
            t.expect(source("Sources/Lumiere/StallWatch.swift").contains(".commonModes"))
            t.expect(source("Scripts/timings.sh").contains("the window did not answer for"),
                     "the report reads the line the meter writes")
        }
        t.test("regression: a launch is timed from its window opening, not from the app's start") {
            // 90th percentile 164 s and worst 37 minutes: the time spent in the menu bar.
            let launch = source("Sources/Lumiere/AppModel+Launch.swift")
            t.expect(launch.contains("func launchOnce() async {\n        openedAt = Date()"))
            t.expect(launch.contains("timeIntervalSince(openedAt)"))
        }
        t.test("regression: a test run in parts does not write into the app's own log") {
            // The parts are LumiereTests1 to 4, and only a name ending in "Tests" was a test.
            t.expect(Diagnostics.fileURL.path.contains("lumiere-test-logs"),
                     "\(ProcessInfo.processInfo.processName) writes to \(Diagnostics.fileURL.path)")
        }
    }
}
