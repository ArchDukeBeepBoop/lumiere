import Foundation
import TestKit
import LumiereKit

/// Measuring playback honestly, and keeping work off it.
@MainActor
func registerPlaybackSmoothnessTests(_ t: TestRunner) async {
    await t.suite("Playback smoothness") { t in
        t.test("regression: drops are counted per file, not since the player opened") {
            var ledger = FrameDropLedger()
            // Two episodes in: mpv's counter already holds 56 from them.
            ledger.reset(dropped: 56, delayed: 3)
            let first = ledger.sample(dropped: 58, delayed: 3)
            t.expectEqual(first.dropped, 2)
            t.expectEqual(first.delayed, 0)
            let later = ledger.sample(dropped: 61, delayed: 4)
            t.expectEqual(later.dropped, 3)
            t.expectEqual(later.delayed, 1)
        }
        t.test("a counter mpv restarted counts from zero, never negative") {
            var ledger = FrameDropLedger()
            ledger.reset(dropped: 40, delayed: 0)
            t.expectEqual(ledger.sample(dropped: 5, delayed: 0).dropped, 5)
        }
        await t.test("regression: a page waiting on playback redraws once the player closes") {
            let activity = PlaybackActivity()
            activity.begin()
            var resumed = false
            let waiter = Task { @MainActor in await activity.untilIdle(); resumed = true }
            await Task.yield()
            t.expect(!resumed, "still waiting while the player is up")
            activity.end()
            await waiter.value
            t.expect(resumed, "redraws when it closes")
            await activity.untilIdle()   // nothing playing: returns at once
        }
    }
}
