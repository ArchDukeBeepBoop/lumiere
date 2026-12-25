import AppKit
import LumiereKit

/// Holds the screens' refresh while nobody can see them. See `UnseenChanges`.
@MainActor
extension AppModel {
    @MainActor private enum Sight {
        static var changes = UnseenChanges()
        static var watching = false
        /// Covered, minimised, hidden or behind the lock screen is not seen.
        static var seen: Bool { NSApp.windows.contains { $0.isVisible && $0.occlusionState.contains(.visible) } }
    }

    /// Whether the screens should take in the server's changes now.
    func screensTakeChanges() -> Bool {
        watchSight()
        return Sight.changes.arrived(seen: Sight.seen)
    }

    private func watchSight() {
        guard !Sight.watching else { return }
        Sight.watching = true
        NotificationCenter.default.addObserver(
            forName: NSWindow.didChangeOcclusionStateNotification, object: nil, queue: .main
        ) { _ in
            MainActor.assumeIsolated {
                guard Sight.seen, Sight.changes.seenAgain() else { return }
                Task { await LibraryChangeFeed.shared.post(LibraryChange(reason: "changes while out of sight", itemId: nil)) }
            }
        }
    }
}
