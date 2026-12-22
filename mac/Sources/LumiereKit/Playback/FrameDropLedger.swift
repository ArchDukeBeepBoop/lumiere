import Foundation

/// Dropped and late frames per stretch of playback, not since the player opened.
///
/// mpv's `frame-drop-count` and `vo-delayed-frame-count` only ever grow for the
/// life of the player, and Next plays the following episode in the same player.
/// The "after 30s" line read them raw, so the third episode of a run reported
/// every drop of the first two as if they had all happened in its opening half
/// minute — which read as episodes stuttering when they started. Each report
/// now says what happened since the last one, starting from zero at each file.
public struct FrameDropLedger: Sendable, Equatable {
    private var dropped: Int64 = 0
    private var delayed: Int64 = 0

    public init() {}

    /// A new file: the counters' current values become the zero.
    public mutating func reset(dropped: Int64, delayed: Int64) {
        self.dropped = dropped
        self.delayed = delayed
    }

    /// What happened since the last sample or reset. A counter that went down
    /// (mpv restarted it) counts from zero rather than going negative.
    public mutating func sample(dropped: Int64, delayed: Int64) -> (dropped: Int64, delayed: Int64) {
        let out = (dropped: dropped >= self.dropped ? dropped - self.dropped : dropped,
                   delayed: delayed >= self.delayed ? delayed - self.delayed : delayed)
        self.dropped = dropped
        self.delayed = delayed
        return out
    }

    /// How often playback is sampled after the first half minute, so a long
    /// film's middle is measured too.
    public static let interval: Duration = .seconds(300)
}
