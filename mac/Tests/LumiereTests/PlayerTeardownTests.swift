import Foundation
import TestKit

/// Guards on the player's lifetime that live in view code, read from source.
@MainActor
func registerPlayerTeardownTests(_ t: TestRunner) {
    t.suite("Player teardown") { t in
        t.test("regression: a player closed while starting never starts its polling loops") {
            let source = (try? String(contentsOfFile: "Sources/Lumiere/Player/PlayerView.swift", encoding: .utf8)) ?? ""
            let start = source.range(of: "await model.start(mpvAvailable: engineAvailable)")
            let guardCheck = source.range(of: "guard !Task.isCancelled else { return }")
            let polling = source.range(of: "startStatisticsPolling()")
            t.expect(start != nil && guardCheck != nil && polling != nil)
            if let start, let guardCheck, let polling {
                t.expect(start.upperBound < guardCheck.lowerBound && guardCheck.upperBound < polling.lowerBound)
            }
        }
        t.test("regression: the library database waits for a lock instead of failing") {
            let source = (try? String(contentsOfFile: "Sources/LumiereKit/Library/LibraryDatabase.swift", encoding: .utf8)) ?? ""
            t.expect(source.contains("busyMode = .timeout("))
        }
    }
}
