import Foundation
import LumiereKit

/// What is moved in Finder is moved here too, as it happens. The server's own look at the disk comes
/// after everything has been still for a while and nothing plays: filing clips one after another
/// between videos, nothing showed for twenty minutes (2026-12-30).
extension AppModel {
    @MainActor enum FinderMoves {
        static let events = FolderEvents()
        /// Named by macOS and not yet paired: the two ends of a move may come apart.
        static var waiting: [String] = []
        static var settling: Task<Void, Never>?
    }

    /// Only where the server is this Mac: another computer's folders are not on it.
    func watchLibraryFolders() async {
        guard let client, client.session.serverURL.host == "127.0.0.1",
              let libraries = try? await client.serverLibraries() else { return }
        let folders = Set(libraries.flatMap(\.folders).map(\.path)).filter { $0.hasPrefix("/") }.sorted()
        guard folders != FinderMoves.events.roots else { return }
        FinderMoves.events.watch(folders) { [weak self] paths in
            Task { @MainActor in self?.heardRenames(paths) }
        }
    }

    func stopWatchingLibraryFolders() {
        FinderMoves.events.stop()
        FinderMoves.settling?.cancel()
        FinderMoves.waiting = []
    }

    private func heardRenames(_ paths: [String]) {
        FinderMoves.waiting.append(contentsOf: paths)
        FinderMoves.settling?.cancel()
        FinderMoves.settling = Task {
            try? await Task.sleep(for: .milliseconds(300))
            guard !Task.isCancelled else { return }
            let heard = FinderMoves.waiting
            FinderMoves.waiting = []
            await followFinder(heard)
        }
    }

    private func followFinder(_ paths: [String]) async {
        let moves = await DiskQueue.read { MovedItems.pairs(paths) { FileManager.default.fileExists(atPath: $0) } }
        guard !moves.isEmpty, let client, let repository else { return }
        // Its answer holds only what the disk bears out and its library has. The server away: its next scan tells.
        guard let followed = try? await client.followMoves(moves).Moves, !followed.isEmpty else { return }
        _ = try? await repository.noteMoved(followed, into: nil)
        Diagnostics.log("[folders] followed \(followed.count) moved in Finder")
        await LibraryChangeFeed.shared.post(LibraryChange(reason: "moved in Finder", itemId: nil))
    }
}
