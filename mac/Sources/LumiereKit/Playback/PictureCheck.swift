import Foundation

/// When the player's picture check runs, and what a slow open says.
///
/// The check — is anything drawn, how is it decoded — ran three seconds after
/// Play whether or not the file had opened. A file on a drive still spinning up
/// took 45 s to open (2026-12-05), so the log said NO PICTURE and "decode:
/// Software" for a film that then played in hardware: the lines used to judge
/// the player were wrong exactly when something was slow.
public enum PictureCheck {
    /// How long to wait for a file to open before saying it has not.
    public static let giveUpAfter: Duration = .seconds(120)
    public static let poll: Duration = .milliseconds(250)
    /// Opens slower than this are worth a line of their own.
    public static let slowOpen: Duration = .seconds(5)

    /// A line for a slow open, naming the likely cause; nil for a normal one.
    public static func slowOpenNote(_ took: Duration) -> String? {
        guard took > slowOpen else { return nil }
        return "[playback] the file took \(took.components.seconds) s to open — usually a drive waking from sleep"
    }
}
