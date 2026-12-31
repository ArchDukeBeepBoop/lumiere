import AppKit
import LumiereKit

/// "Show in Finder", the same everywhere a title has a menu.
extension AppModel {

    /// The command for these titles, or nil where there is nothing on this Mac to show.
    func showInFinder(_ items: [ItemRecord]) -> (() -> Void)? {
        let isHere = client?.session.serverURL.host == "127.0.0.1"
        let shown = items.filter { FinderPlace.offers($0, serverIsHere: isHere) }
        guard !shown.isEmpty, repository != nil else { return nil }
        return { Task { await self.reveal(shown) } }
    }

    private func reveal(_ items: [ItemRecord]) async {
        guard let repository else { return }
        var paths: [String] = []
        for item in items {
            if let path = try? await repository.placeOnDisk(item) { paths.append(path) }
        }
        let asked = paths
        // The disk may be asleep, and the first look at it waits until it turns.
        let (found, trouble) = await DiskQueue.read { () -> ([URL], String) in
            let exists = { FileManager.default.fileExists(atPath: $0) }
            let there = asked.filter(exists).map { URL(fileURLWithPath: $0, isDirectory: false) }
            return (there, there.isEmpty ? FinderPlace.trouble(asked, exists: exists) : "")
        }
        guard !found.isEmpty else { return report(trouble) }
        NSWorkspace.shared.activateFileViewerSelecting(found)
    }
}
