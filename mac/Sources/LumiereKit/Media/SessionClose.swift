import Foundation

/// What to do with a file that finished loading, given whether the player was
/// closed while it loaded.
///
/// Starting a session awaits a lot — the server's playback info (up to four
/// seconds), the stream URL, the engine's load (up to thirty). Closing the player
/// in that window ran `finish()` before any engine existed, so it stopped nothing;
/// then the load completed and the file played on with no player on screen and
/// nothing to stop it from. A load that lands after the close is discarded.
public enum SessionClose {
    public enum Outcome: Equatable, Sendable {
        /// Still open: carry on and play.
        case play
        /// Closed while loading: stop the engine, report nothing, play nothing.
        case discard
    }

    public static func afterLoad(closed: Bool) -> Outcome {
        closed ? .discard : .play
    }
}
