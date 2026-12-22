import Foundation
import GRDB

/// What may be named in this room, for lists kept as names rather than items.
/// A name carries no library, so `visible` can't judge it.
public extension LibraryRepository {

    /// The studios with a title in this room. Nil when the cache can't be read.
    func studiosInRoom(_ names: [String]) async -> [String]? {
        await inRoom(names, matching: Self.studioMatchSQL, pattern: Self.studioPattern)
    }

    /// The shows, by name, that are in this room. Nil when the cache can't be read.
    func showsInRoom(_ names: [String]) async -> [String]? {
        await inRoom(names, matching: #"item.type = 'Series' AND item.name LIKE ? ESCAPE '\'"#,
                     pattern: Self.escapedForLike)
    }

    /// A row with no library doesn't count: `privacyFilter` lets those through,
    /// and here one would put a private name on show.
    private func inRoom(_ names: [String], matching match: String,
                        pattern: @escaping @Sendable (String) -> String) async -> [String]? {
        guard !names.isEmpty else { return [] }
        let privacy = privacyFilter() ?? "1"
        return try? await database.writer.read { [serverId] db in
            try names.filter { name in
                try Bool.fetchOne(db, sql: """
                    SELECT EXISTS (SELECT 1 FROM item WHERE item.serverId = ?
                    AND item.libraryId IS NOT NULL AND \(privacy) AND \(match))
                    """, arguments: [serverId, pattern(name)]) ?? false
            }
        }
    }
}
