import Foundation

/// Whether a video is up, for work that should wait until it is closed.
///
/// A show's page watches the cache for any change to its episodes' watch
/// state, resume positions included — and while one of them plays, the server
/// reports a new position every few seconds and the feed writes it, so the page
/// behind the film re-read itself about every ten seconds for nothing anyone
/// could see. It now waits here, and redraws once when the player closes.
@MainActor
public final class PlaybackActivity {
    public static let shared = PlaybackActivity()

    private var open = 0
    private var waiters: [CheckedContinuation<Void, Never>] = []

    public init() {}

    public var isActive: Bool { open > 0 }

    public func begin() { open += 1 }

    public func end() {
        open = max(0, open - 1)
        guard open == 0 else { return }
        let ready = waiters
        waiters = []
        ready.forEach { $0.resume() }
    }

    /// Returns at once when nothing plays; otherwise when the last player closes.
    public func untilIdle() async {
        guard isActive else { return }
        await withCheckedContinuation { waiters.append($0) }
    }
}
