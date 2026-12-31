import Foundation

/// Tells when the main thread kept the window waiting, and whether it was
/// working or waiting for something: a disk, a lock, or a Mac busy with other
/// work. macOS writes a report only after several seconds, and never for the
/// stutters that make an app feel slow.
public struct StallMeter: Sendable {
    /// Shorter than this is a slow frame, not a stall.
    public static let limit: TimeInterval = 0.5

    private var woke: (clock: TimeInterval, work: TimeInterval)?

    public init() {}

    /// The main thread has something to do. `work` is its own computing time so far.
    public mutating func wakes(clock: TimeInterval, work: TimeInterval) {
        woke = (clock, work)
    }

    /// It is done and waits for the next event. The line to log, if it took long.
    public mutating func rests(clock: TimeInterval, work: TimeInterval) -> String? {
        guard let began = woke else { return nil }
        woke = nil
        let seconds = clock - began.clock
        guard seconds >= Self.limit else { return nil }
        return String(format: "[stall] the window did not answer for %.2fs, %.2fs of it working",
                      seconds, min(seconds, max(0, work - began.work)))
    }
}
