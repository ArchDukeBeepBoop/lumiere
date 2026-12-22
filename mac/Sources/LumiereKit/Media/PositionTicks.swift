import Foundation

/// How often the playing position reaches the screen.
///
/// mpv reports `time-pos` on every frame — 24 to 60 times a second — and each
/// report set the player's observed position, so SwiftUI redrew the scrubber,
/// the timecodes and everything else that reads it on every frame. mpv draws on
/// the main thread too, so the redraws and the frames competed for it: a choppy
/// picture and controls that answered late, which closing other apps could not
/// help. A quarter of a second is finer than any timecode or scrubber can show.
public enum PositionTicks {
    public static let resolution: Double = 0.25

    /// Whether a reported position should replace the one on screen.
    public static func shouldPublish(_ new: Double, over shown: Double) -> Bool {
        // Backwards is a seek or a restart: always, at once.
        if new < shown { return true }
        return new - shown >= resolution
    }
}
