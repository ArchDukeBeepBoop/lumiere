import Foundation
import GRDB

/// Where a title is on this Mac, for "Show in Finder".
public enum FinderPlace {

    /// Whether the command can do anything: a file or folder behind the title, on this Mac.
    /// A path from a server elsewhere is a place on that computer.
    public static func offers(_ item: ItemRecord, serverIsHere: Bool) -> Bool {
        guard serverIsHere || item.serverId == LocalLibrary.serverId else { return false }
        if !(item.path ?? "").isEmpty { return true }
        return item.itemType == .season || item.itemType == .series
    }

    /// What to say instead of opening Finder on nothing.
    public static func trouble(_ paths: [String], exists: (String) -> Bool) -> String {
        for path in paths {
            if let disk = LocalPresence.volumeRoot(of: path), !exists(disk) {
                return "The disk “\((disk as NSString).lastPathComponent)” isn’t connected."
            }
        }
        return paths.count > 1 ? "These aren’t on the disk any more." : "It isn’t on the disk any more."
    }
}

public extension LibraryRepository {
    /// The title's own file or folder. A season kept loose in its show's folder has none, and is
    /// where its first episode is.
    func placeOnDisk(_ item: ItemRecord) async throws -> String? {
        if let path = item.path, !path.isEmpty { return path }
        let column = item.itemType == .season ? "seasonId" : "seriesId"
        let episode = try await database.writer.read { db in
            try String.fetchOne(db, sql: """
                SELECT path FROM item WHERE \(column) = ? AND type = 'Episode' AND path <> ''
                ORDER BY parentIndexNumber, indexNumber LIMIT 1
                """, arguments: [item.id])
        }
        return episode.map { ($0 as NSString).deletingLastPathComponent }
    }
}
