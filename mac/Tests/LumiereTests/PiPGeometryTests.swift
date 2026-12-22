import CoreGraphics
import Foundation
import TestKit
import LumiereKit

/// Picture in picture's placement rules, as the browsers behave.
@MainActor
func registerPiPGeometryTests(_ t: TestRunner) {
    let screen = CGRect(x: 0, y: 0, width: 1440, height: 900)

    t.suite("Picture in Picture placement") { t in
        t.test("the window keeps the video's shape") {
            t.expectEqual(PiPGeometry.aspect(fromResolution: "1920 × 1080"), 1920.0 / 1080.0)
            t.expectEqual(PiPGeometry.aspect(fromResolution: "1440 × 1080"), 1440.0 / 1080.0)
            // Unknown or nonsense: 16:9, never a sliver.
            t.expectEqual(PiPGeometry.aspect(fromResolution: nil), 16.0 / 9.0)
            t.expectEqual(PiPGeometry.aspect(fromResolution: "1920 × 1"), 3.0)
        }

        t.test("let go anywhere, it snaps to the nearest corner") {
            let nearTopLeft = CGRect(x: 300, y: 600, width: 400, height: 225)
            let snapped = PiPGeometry.snapped(nearTopLeft, in: screen)
            t.expectEqual(snapped.origin, CGPoint(x: 16, y: 900 - 16 - 225))
            let nearBottomRight = CGRect(x: 900, y: 100, width: 400, height: 225)
            t.expectEqual(PiPGeometry.snapped(nearBottomRight, in: screen).origin,
                          CGPoint(x: 1440 - 16 - 400, y: 16))
        }

        t.test("it opens where it was left, or bottom right the first time") {
            let first = PiPGeometry.opening(last: nil, aspect: 16.0 / 9.0, in: screen)
            t.expectEqual(first, CGRect(x: 1440 - 16 - 400, y: 16, width: 400, height: 225))
            let left = CGRect(x: 16, y: 704, width: 320, height: 180)
            t.expectEqual(PiPGeometry.opening(last: left, aspect: 16.0 / 9.0, in: screen), left)
            // A frame from a larger screen no longer on this one: the default again.
            let gone = CGRect(x: 2400, y: 16, width: 400, height: 225)
            t.expectEqual(PiPGeometry.opening(last: gone, aspect: 16.0 / 9.0, in: screen), first)
        }

        t.test("never smaller than a readable picture nor larger than most of the screen") {
            t.expectEqual(PiPGeometry.size(width: 50, aspect: 16.0 / 9.0, in: screen).width, 240)
            t.expectEqual(PiPGeometry.size(width: 5000, aspect: 16.0 / 9.0, in: screen).width, 864)
        }
    }
}
