import Foundation

/// How far the skip buttons jump.
///
/// The skip buttons are one control in four places: either side of Play, in the
/// picture-in-picture window, the Playback menu's Skip Back and Skip Forward
/// (⌘[ ⌘]), and the skip buttons macOS draws for whatever is playing — Control
/// Center and headphones. They disagreed: 15 seconds beside Play, 10 in picture
/// in picture, and the arrow keys' step in Control Center. Now each asks here.
///
/// The arrow keys, J / L and a double-click on the picture's sides are stepping,
/// not these buttons, and keep their own setting (`Preference.seekStepSeconds`).
public enum SkipInterval {
    /// What Settings offers. Each has a symbol in SF Symbols, both ways.
    public static let choices = [5, 10, 15]

    /// The interval in force for a stored value: the value itself when Settings
    /// offers it, otherwise the default — for a hand-edited preference, or a
    /// later build's choice opened in this one — rather than a button with no
    /// icon on it.
    public static func seconds(stored: Int) -> Int {
        choices.contains(stored) ? stored : Preference.skipSeconds.defaultValue
    }

    /// The interval in force now. Read when a button is pressed rather than when
    /// it was drawn, so a change in Settings reaches a player already open — and
    /// the media keys, which are registered once per launch.
    public static var current: Int { seconds(stored: Preference.skipSeconds.value) }

    /// The jump, signed.
    public static func offset(_ seconds: Int, forward: Bool) -> Double {
        Double(forward ? seconds : -seconds)
    }

    /// The arrow with the number on it.
    public static func symbol(_ seconds: Int, forward: Bool) -> String {
        (forward ? "goforward." : "gobackward.") + String(seconds)
    }

    /// A button's tooltip.
    public static func help(_ seconds: Int, forward: Bool) -> String {
        "\(forward ? "Forward" : "Back") \(seconds) seconds"
    }

    /// The Playback menu's item.
    public static func menuTitle(_ seconds: Int, forward: Bool) -> String {
        "Skip \(forward ? "Forward" : "Back") \(seconds) Seconds"
    }
}
