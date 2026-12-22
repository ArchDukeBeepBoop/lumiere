import Foundation

/// The mpv options for smooth motion, as a pure answer so they are tested.
///
/// What VLC does by having its video output follow the display, mpv does with
/// `video-sync=display-resample`: frames timed to the screen's refresh, the
/// audio nudged imperceptibly to match, and `interpolation` blending the odd
/// frame so a 24 fps film on a 60 Hz screen moves evenly instead of stepping
/// 3:2. Embedded through the render API, mpv cannot see the display, so its
/// rate is passed in. `oversample` is the cheapest interpolation — right for
/// this Mac's Radeon, which also draws the controls.
public enum SmoothMotion {
    public static func options(enabled: Bool, displayFPS: Double) -> [(String, String)] {
        guard enabled, displayFPS >= 24 else {
            return [("video-sync", "audio"), ("interpolation", "no")]
        }
        return [
            ("video-sync", "display-resample"),
            ("display-fps-override", String(format: "%.3f", displayFPS)),
            ("interpolation", "yes"),
            ("tscale", "oversample"),
            // Late frames dropped by the output rather than letting the clock slip.
            ("framedrop", "vo"),
        ]
    }
}
