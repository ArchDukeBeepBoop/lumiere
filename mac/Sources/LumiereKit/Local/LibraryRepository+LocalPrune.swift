import Foundation
import GRDB

/// Whether a file this Mac once opened is gone, as opposed to unreachable.
///
/// A file on a drive that is not plugged in is not deleted: its volume is simply
/// absent, and dropping its rows would lose the place in every film on it the
/// moment the drive is out. Only a missing file on a present volume is gone.
public enum LocalPresence {
    public static func volumeRoot(of path: String) -> String? {
        let parts = path.split(separator: "/", omittingEmptySubsequences: true)
        guard parts.count >= 2, parts[0] == "Volumes" else { return nil }
        return "/Volumes/\(parts[1])"
    }

    public static func isGone(_ path: String, exists: (String) -> Bool) -> Bool {
        guard !path.isEmpty else { return false }
        if let root = volumeRoot(of: path), !exists(root) { return false }
        return !exists(path)
    }
}

public extension LibraryRepository {
    /// Drops the rows, and the places, of files and folders on this Mac that have
    /// been deleted — they stayed in On This Computer and its folders for good
    /// (676 of 1,341 opened files, 2026-12-21). Returns how many went.
    @discardableResult
    func pruneMissingLocalFiles(
        exists: @escaping @Sendable (String) -> Bool = { FileManager.default.fileExists(atPath: $0) }
    ) async throws -> Int {
        let rows = try await database.writer.read { db in
            try Row.fetchAll(db, sql: "SELECT id, path FROM item WHERE serverId = ? AND path IS NOT NULL AND path != ''",
                             arguments: [LocalLibrary.serverId])
                .map { (id: $0["id"] as String, path: $0["path"] as String) }
        }
        let gone = await DiskQueue.read { rows.filter { LocalPresence.isGone($0.path, exists: exists) }.map(\.id) }
        guard !gone.isEmpty else { return 0 }
        try await database.writer.write { db in
            for id in gone {
                try db.execute(sql: "DELETE FROM userData WHERE itemId = ?", arguments: [id])
                try db.execute(sql: "DELETE FROM item WHERE id = ?", arguments: [id])
            }
        }
        LibraryChangeFeed.shared.note("deleted files forgotten", itemId: gone[0])
        return gone.count
    }
}
