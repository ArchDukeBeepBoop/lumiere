import Foundation
import TestKit
import LumiereKit

/// The playing position reaches the screen four times a second, not every frame.
@MainActor
func registerPositionTicksTests(_ t: TestRunner) {
    t.suite("Playing position") { t in
        t.test("regression: a second of 60 fps ticks redraws the controls 4 times, not 60") {
            // Every frame used to redraw the scrubber and timecodes on the thread
            // mpv draws on: a choppy picture and late controls.
            var shown = 0.0
            var redraws = 0
            for frame in 1...60 {
                let reported = Double(frame) / 60
                if PositionTicks.shouldPublish(reported, over: shown) {
                    shown = reported
                    redraws += 1
                }
            }
            t.expectEqual(redraws, 4)
        }

        t.test("a jump backwards — a seek or a restart — shows at once") {
            t.expect(PositionTicks.shouldPublish(10.0, over: 10.1))
            t.expect(PositionTicks.shouldPublish(0, over: 1_200))
            t.expect(!PositionTicks.shouldPublish(10.1, over: 10.0))
        }
    }
}
