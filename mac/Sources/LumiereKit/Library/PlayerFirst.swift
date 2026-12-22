import Foundation

/// What is playing comes first; everything else waits.
///
/// mpv draws on this app's main thread (see `MPVRendererTests` for why it
/// must), so any other main-thread work during playback is a frame that may
/// not be drawn. Background work that can wait — the change feed, the Dock
/// menu, the change watch, artwork, syncing — waits until playback stops.
/// The server holds its own scheduled passes the same way and runs below the
/// player's priority (`background.Watching`, `background.LowerPriority`).
public enum PlayerFirst {
    /// How often a held task looks again. Short enough that the work resumes
    /// within seconds of the film ending, long enough to cost nothing.
    public static let recheck: Duration = .seconds(5)

    /// Waits while `playing()` says something plays. True if it waited at
    /// all, false if nothing was playing; returns early on cancellation.
    @MainActor @discardableResult
    public static func holdWhilePlaying(
        _ playing: () -> Bool,
        sleep: (Duration) async -> Void = { try? await Task.sleep(for: $0) }
    ) async -> Bool {
        guard playing() else { return false }
        while playing(), !Task.isCancelled {
            await sleep(recheck)
        }
        return true
    }
}
