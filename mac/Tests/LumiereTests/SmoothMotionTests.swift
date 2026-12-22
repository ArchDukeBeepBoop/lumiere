import Foundation
import TestKit
import LumiereKit

/// Smooth motion: frames paced to the display, as VLC's video output is.
@MainActor
func registerSmoothMotionTests(_ t: TestRunner) {
    t.suite("Smooth motion") { t in
        t.test("regression: off unless asked for — it looked worse than plain timing when it shipped on") {
            t.expect(!Preference.smoothMotion.defaultValue)
        }
        t.test("on: timed to the display, told its rate, lightly interpolated, late frames dropped") {
            let options = Dictionary(uniqueKeysWithValues: SmoothMotion.options(enabled: true, displayFPS: 60))
            t.expectEqual(options["video-sync"], "display-resample")
            t.expectEqual(options["display-fps-override"], "60.000")
            t.expectEqual(options["interpolation"], "yes")
            t.expectEqual(options["framedrop"], "vo")
        }
        t.test("off, or a display rate that cannot be trusted: frames as the file times them") {
            for options in [SmoothMotion.options(enabled: false, displayFPS: 60),
                            SmoothMotion.options(enabled: true, displayFPS: 0)] {
                let map = Dictionary(uniqueKeysWithValues: options)
                t.expectEqual(map["video-sync"], "audio")
                t.expectEqual(map["interpolation"], "no")
            }
        }
    }
}
