import Foundation
import GRDB

/// Applying the server's change feed to the cache.
///
/// Lumiere's server numbers every item added, changed or removed, and answers
/// "what happened since change N?" — see `JellyfinClient.changes(since:)`. That
/// replaces reading the newest 400 rows of every library and walking each one
/// in full once a week, which could not see a deletion, a rename or an edit
/// until the week was up. A real Jellyfin has no feed; the old passes still
/// serve it.
extension LibraryRepository {

    /// What one batch of the feed did, for the sync panel's line.
    public struct FeedResult: Sendable {
        public var changed = 0
        public var removed = 0
    }

    /// Item types the cache holds. Music is read live, never cached — the
    /// library sync skips music libraries for the same reason.
    private static let feedSkipsTypes: Set<String> = ["Audio", "MusicAlbum", "MusicArtist", "Playlist"]

    /// Fetches the changed items, writes them, and removes the removed ones.
    /// Only into `libraryIds` — the libraries the sync reads.
    public func applyChanges(
        changed: [String], removed: [String], libraryIds known: Set<String>
    ) async throws -> FeedResult {
        var result = FeedResult()

        for chunk in stride(from: 0, to: changed.count, by: 150).map({ Array(changed[$0..<min($0 + 150, changed.count)]) }) {
            try Task.checkCancellation()
            let response = try await client.items(
                recursive: true, limit: chunk.count, ids: chunk, fields: .listWithVersions
            )
            let existing: [String: String] = try await database.writer.read { db in
                let rows = try Row.fetchAll(db, sql: "SELECT id, libraryId FROM item WHERE id IN (\(chunk.map { _ in "?" }.joined(separator: ",")))",
                                            arguments: StatementArguments(chunk))
                return Dictionary(rows.compactMap { row -> (String, String)? in
                    guard let id: String = row["id"], let lib: String = row["libraryId"] else { return nil }
                    return (id, lib)
                }, uniquingKeysWith: { a, _ in a })
            }
            let now = Date()
            let byLibrary = Dictionary(grouping: response.items.filter { item in
                !Self.feedSkipsTypes.contains(item.type.rawValue)
            }) { item in item.topParentId ?? existing[item.id] ?? "" }
            result.changed += try await database.writer.write { [serverId] db -> Int in
                var written = 0
                for (libraryId, items) in byLibrary where known.contains(libraryId) {
                    try Self.writeItems(items, libraryId: libraryId, serverId: serverId, now: now, db: db)
                    written += items.count
                }
                try Self.refreshShowDates(of: response.items.compactMap { $0.type == .series ? $0.id : $0.seriesId }, in: db)
                // A page that showed the old version is stale the moment this lands.
                for id in chunk {
                    try db.execute(sql: "DELETE FROM itemDetail WHERE itemId = ?", arguments: [id])
                }
                return written
            }
        }

        if !removed.isEmpty {
            result.removed = try await database.writer.write { db -> Int in
                var count = 0
                let shows = try ItemRecord.filter(removed.contains(Column("id"))).fetchAll(db).compactMap(\.seriesId)
                for id in removed {
                    if try ItemRecord.deleteOne(db, key: id) { count += 1 }
                    try UserDataRecord.deleteOne(db, key: id)
                    try ItemVersionRecord.filter(Column("itemId") == id).deleteAll(db)
                    try db.execute(sql: "DELETE FROM itemDetail WHERE itemId = ?", arguments: [id])
                }
                try Self.refreshShowDates(of: shows, in: db)
                return count
            }
        }
        return result
    }
}
