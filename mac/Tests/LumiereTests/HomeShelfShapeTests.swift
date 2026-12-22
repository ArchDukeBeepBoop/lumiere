import Foundation
import LumiereKit
import TestKit

@MainActor
func registerHomeShelfShapeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Home's shelves vary in shape") { t in
        // regression: every shelf but Continue Watching and Next Up was a row of posters (2026-12-19).
        t.test("regression: discovery rows go wide, Latest rows take turns, the rest stay posters") {
            t.expectEqual(HomeShelfShapes.shape(for: .recentlyAdded, varied: true), .wide)
            t.expectEqual(HomeShelfShapes.shape(for: .becauseYouWatched, varied: true), .wide)
            t.expectEqual(HomeShelfShapes.shape(for: .continueSeries, varied: true), .wide)
            t.expectEqual(HomeShelfShapes.shape(for: .latest(libraryId: "a"), latestPosition: 0, varied: true), .poster)
            t.expectEqual(HomeShelfShapes.shape(for: .latest(libraryId: "b"), latestPosition: 1, varied: true), .wide)
            t.expectEqual(HomeShelfShapes.shape(for: .forgotten, varied: true), .poster)
            t.expectEqual(HomeShelfShapes.shape(for: .pinnedCollections, varied: true), .poster)
        }
        t.test("switched off, every shelf is posters; the switch follows the room") {
            t.expectEqual(HomeShelfShapes.shape(for: .recentlyAdded, varied: false), .poster)
            t.expectEqual(HomeShelfShapes.shape(for: .latest(libraryId: "b"), latestPosition: 1, varied: false), .poster)
            t.expect(Preference.homeVariedShelves.defaultValue)
            t.expect(RoomPreferences.keys.contains(Preference.homeVariedShelves.name))
        }
        t.test("both layouts draw their shelves through the one shaped row") {
            t.expect(source("Sources/Lumiere/Home/HeroHomeView+Rows.swift").contains("ShapedShelfCards("))
            t.expect(source("Sources/Lumiere/Home/ClassicHomeView+Rows.swift").contains("ShapedShelfCards("))
            t.expect(source("Sources/Lumiere/Home/ShapedShelfCards.swift").contains("metadata: metadata(entry)"))
        }
    }
}

@MainActor
func registerLaunchStepTests(_ t: TestRunner) {
    t.suite("Launch steps") { t in
        // regression: two 46-second launches left no trace of which step held them (2026-12-19).
        t.test("regression: a slow launch step names itself; a quick one says nothing") {
            t.expectEqual(LaunchSteps.line("privacy", seconds: 0.4), nil)
            t.expectEqual(LaunchSteps.line("opening the cache", seconds: 45.2),
                          "[launch] slow step: opening the cache took 45.2s")
            let start = (try? String(contentsOfFile: #filePath.replacingOccurrences(
                of: "Tests/LumiereTests/HomeShelfShapeTests.swift", with: "Sources/Lumiere/AppModel.swift"),
                encoding: .utf8)) ?? ""
            for step in ["opening the cache", "privacy", "reading the libraries"] {
                t.expect(start.contains("launchStep(\"\(step)\")"), "\(step) is timed")
            }
        }
    }
}
