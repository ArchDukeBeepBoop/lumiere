import Foundation

/// Changes that arrive while no window can be seen, held for one refresh.
///
/// Each batch the server sent rebuilt Home behind the lock screen, 6.5 s of
/// work every 20 s while a scan ran (2026-12-24). The cache is still written;
/// only the drawing waits.
public struct UnseenChanges: Sendable {
    private var owed = false
    public init() {}

    /// Whether to refresh the screens now. False keeps the refresh owed.
    public mutating func arrived(seen: Bool) -> Bool {
        if !seen { owed = true }
        return seen
    }

    /// A window came back into sight: whether a refresh was owed. Once.
    public mutating func seenAgain() -> Bool {
        defer { owed = false }
        return owed
    }
}
