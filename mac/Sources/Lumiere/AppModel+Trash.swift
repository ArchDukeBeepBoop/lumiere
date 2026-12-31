import Foundation
import LumiereKit

/// The banner after a Move to Trash, with the way back.
@MainActor
extension AppModel {

    /// Says what went to the Trash and offers Undo: for ten minutes the server can put back
    /// the files and the titles, with their match, pictures, collections and watch history.
    /// After that, the Trash itself is the way back.
    func reportTrashed(_ name: String) {
        report("\(name) moved to the Trash.") { [weak self] in await self?.undoTrash(name) }
    }

    /// What came back reaches the pages through the change feed.
    private func undoTrash(_ name: String) async {
        guard let client else { return }
        do {
            let back = try await client.untrashLast()
            report(back > 0 ? "\(name) is back." : "Nothing could be put back. Look in the Trash.")
        } catch JellyfinError.httpError(status: 410, _) {
            report("Too late to undo here. \(name) is still in the Trash.")
        } catch {
            // Its drive is away, or the server is: the server still knows, so Undo stays.
            report(ConnectionState.message(for: error)) { [weak self] in await self?.undoTrash(name) }
        }
    }
}
