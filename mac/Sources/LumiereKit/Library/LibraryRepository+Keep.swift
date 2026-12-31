import Foundation
import GRDB

/// Putting what the server sent into the cache, only where it differs from what
/// is there.
///
/// Every pass used to write every row again with a fresh date on it. One full
/// read of an unchanged library cost 2.1 GB of disk and two minutes of a
/// processor (macOS reported it, 2026-12-27), and told Home and every open page
/// to rebuild after each library.
extension LibraryRepository {

    /// What the cache holds for one page of items, in four reads rather than
    /// five an item.
    struct Held {
        let items: [String: ItemRecord]
        let userData: [String: UserDataRecord]
        let versions: [String: Set<ItemVersionRecord>]
        /// Items this Mac has news of that the server has not been told yet:
        /// until it is delivered, that is the newer truth. See `PlaybackOutbox`.
        let waiting: Set<String>

        init(_ ids: [String], in db: Database) throws {
            let theirs = ids.contains(Column("itemId"))
            items = Dictionary(try ItemRecord.filter(ids.contains(Column("id"))).fetchAll(db).map { ($0.id, $0) },
                               uniquingKeysWith: { $1 })
            userData = Dictionary(try UserDataRecord.filter(theirs).fetchAll(db).map { ($0.itemId, $0) },
                                  uniquingKeysWith: { $1 })
            versions = Dictionary(grouping: try ItemVersionRecord.filter(theirs).fetchAll(db), by: \.itemId)
                .mapValues { Set($0) }
            waiting = Set(try PlaybackOutboxRecord.filter(theirs).fetchAll(db).map(\.itemId))
                .union(try WriteOutboxRecord.filter(theirs).fetchAll(db).map(\.itemId))
        }
    }

    /// Whether it wrote. When a row was last read is not news, except on one no
    /// library holds: those are cleared an hour after they were last asked for
    /// (`pruneUnreachableRows`).
    @discardableResult
    static func keep(_ fresh: ItemRecord, over held: ItemRecord?, in db: Database) throws -> Bool {
        guard let held else {
            try fresh.save(db)
            return true
        }
        var fresh = fresh
        // Dates worked out here, which no answer from the server carries.
        fresh.carryContentDate(from: held)
        if fresh.libraryId != nil || fresh.extraType != nil {
            let read = fresh.syncedAt
            fresh.syncedAt = held.syncedAt
            // As stored, not as decoded: a date can arrive finer than the cache keeps.
            if fresh == held || fresh.databaseEquals(held) { return false }
            fresh.syncedAt = read
        }
        return try fresh.updateChanges(db, from: held)
    }

    @discardableResult
    static func keep(_ fresh: UserDataRecord, over held: UserDataRecord?, in db: Database) throws -> Bool {
        guard let held else {
            try fresh.save(db)
            return true
        }
        var same = fresh
        same.updatedAt = held.updatedAt
        if same == held || same.databaseEquals(held) { return false }
        return try fresh.updateChanges(db, from: held)
    }

    /// Writes a page of items as a sync does: the row, its versions, and its
    /// watch state. Shared by the library pass and the change feed, so the two
    /// can never store an item differently. Answers how many items had news.
    @discardableResult
    static func writeItems(
        _ items: [JellyfinItem], libraryId: String, serverId: String, now: Date, db: Database
    ) throws -> Int {
        let held = try Held(items.map(\.id), in: db)
        var written = 0
        for item in items {
            var record = ItemRecord(from: item, serverId: serverId, syncedAt: now)
            // The owning library, stamped by the caller rather than read from
            // the item. Jellyfin only returns ParentId when Fields asks for it,
            // and `.list` does not — so this was NULL on all 40,000 rows, every
            // library grid came back empty, and the stale-item sweep, which
            // matches on this column, never removed anything.
            record.libraryId = libraryId
            var isNews = try keep(record, over: held.items[item.id], in: db)

            // The files this item swallowed, if any. Replaced wholesale so a
            // file removed on disk does not linger as a phantom row.
            let sources = item.mediaSources ?? []
            let versions = Set((sources.count > 1 ? sources : []).map {
                ItemVersionRecord(itemId: item.id, sourceId: $0.id, path: $0.path, name: $0.name)
            })
            if versions != held.versions[item.id] ?? [] {
                try ItemVersionRecord.filter(Column("itemId") == item.id).deleteAll(db)
                for version in versions { try version.insert(db) }
                isNews = true
            }
            if let userData = item.userData, !held.waiting.contains(item.id) {
                let state = UserDataRecord(itemId: item.id, from: userData, updatedAt: now)
                if try keep(state, over: held.userData[item.id], in: db) { isNews = true }
            }
            if isNews { written += 1 }
        }
        return written
    }

    /// Writes freshly fetched items into the cache so a second visit is instant.
    /// Caches items fetched outside the ordinary library sync — extras, similar
    /// titles, a collection's members.
    ///
    /// Preserves `parentId`/`libraryId` from whatever is already cached for each
    /// item. Neither ever comes from the item's own JSON — `libraryId` is stamped
    /// from the *request* during a real sync, and is not present here at all — so
    /// building a fresh `ItemRecord` and saving it were silently wiping both to nil
    /// on every call. That surfaced as collection members grouping under "Other"
    /// no matter which library they actually lived in: opening the collection page
    /// re-cached each member and erased the very column their shelf was grouped by.
    func cache(items: [JellyfinItem]) async throws {
        guard !items.isEmpty else { return }
        let now = Date()
        let serverId = self.serverId
        try await database.writer.write { db in
            let held = try Held(items.map(\.id), in: db)
            for item in items {
                let existing = held.items[item.id]
                var record = ItemRecord(from: item, serverId: serverId, syncedAt: now)
                // parentId can arrive in this JSON, so a fresh value wins; libraryId
                // never does, so the cached one is the only one that ever exists.
                record.parentId = record.parentId ?? existing?.parentId
                record.libraryId = existing?.libraryId
                try Self.keep(record, over: existing, in: db)
                if let userData = item.userData, !held.waiting.contains(item.id) {
                    try Self.keep(UserDataRecord(itemId: item.id, from: userData, updatedAt: now),
                                  over: held.userData[item.id], in: db)
                }
            }
        }
    }
}
