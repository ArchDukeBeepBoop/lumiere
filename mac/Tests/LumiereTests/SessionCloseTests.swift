import Foundation
import TestKit
import LumiereKit

/// Closing the player while it is still loading.
@MainActor
func registerSessionCloseTests(_ t: TestRunner) {
    t.suite("Closing while loading") { t in
        t.test("regression: a file that finishes loading after the player closed does not play") {
            // finish() ran before the engine existed and stopped nothing; the load
            // then landed and played with no player on screen.
            t.expectEqual(SessionClose.afterLoad(closed: true), .discard)
        }
        t.test("a player still open plays what it loaded") {
            t.expectEqual(SessionClose.afterLoad(closed: false), .play)
        }
    }
}
