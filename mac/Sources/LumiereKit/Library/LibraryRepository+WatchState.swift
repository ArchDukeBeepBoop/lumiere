import Foundation
import GRDB

extension LibraryRepository {

    /// Marks an item watched or unwatched.
    ///
    /// Writes locally first, then tells the server. The local write is what makes
    /// the tick appear the instant you click rather than after a round trip; if
    /// the server rejects it, the value is put back rather than left lying.
    @discardableResult
    public func setPlayed(itemId: String, played: Bool) async -> Bool {
        let before = await applyLocalWatchState(itemId: itemId, played: played)
        return await sendPlayed(itemId: itemId, played: played, before: before)
    }

    /// Forgets an item was ever started: no tick, no resume position, no
    /// last-played date. Its star stays. A season, show or folder clears
    /// everything under it.
    ///
    /// Not `setPlayed(played: false)`, which leaves a part-watched item's
    /// position where it was. The server clears position and date itself when
    /// told an item is unplayed; a stop report at zero on top of that would
    /// stamp it as watched just now.
    @discardableResult
    public func clearWatchState(itemId: String) async -> Bool {
        let before = await applyLocalWatchState(itemId: itemId, played: false, clearsHistory: true)
        guard await sendPlayed(itemId: itemId, played: false, before: before) else { return false }
        // A position still waiting to be sent would bring it all back.
        try? await database.writer.write { db in
            _ = try PlaybackOutboxRecord.filter(Column("itemId") == itemId).deleteAll(db)
        }
        return true
    }

    /// Tells the server, keeping the change for later when it is away and
    /// putting every row back as it was when it refuses.
    private func sendPlayed(itemId: String, played: Bool, before: [String: UserDataRecord?]) async -> Bool {
        // A file on this Mac has no server row.
        if LocalLibrary.isLocal(itemId: itemId) { return true }
        let asked = Date()
        do {
            try await client.markPlayed(itemId: itemId, played: played)
            await settleWrite(itemId: itemId, kind: .played, by: asked)
            await adoptServerWatchState(around: itemId)
            return true
        } catch {
            if ConnectionState.mayNotHaveArrived(error) {
                await enqueueWrite(itemId: itemId, kind: .played, value: played)
                return true
            }
            await putBack(before, around: itemId)
            return false
        }
    }

    private func putBack(_ rows: [String: UserDataRecord?], around itemId: String) async {
        try? await database.writer.write { db in
            for (id, row) in rows {
                if let row { try row.save(db) } else { _ = try UserDataRecord.deleteOne(db, key: id) }
            }
            for container in try Self.ancestors(of: itemId, in: db) {
                try Self.recountUnplayed(container, in: db)
            }
        }
        LibraryChangeFeed.shared.note("watch state put back", itemId: itemId)
    }

    /// - Parameter clearsHistory: on the way to unwatched, also drop resume
    ///   positions, play counts and last-played dates.
    /// - Returns: every row it changed as it was before, nil for one that did
    ///   not exist.
    @discardableResult
    func applyLocalWatchState(
        itemId: String, played: Bool, clearsHistory: Bool = false
    ) async -> [String: UserDataRecord?] {
        let before = try? await database.writer.write { db -> [String: UserDataRecord?] in
            var before: [String: UserDataRecord?] = [:]
            // The item, and everything playable under it: marking a season
            // marks its episodes, which is what the server does and what the
            // strip has to show before the server's answer comes back. Extras
            // are left alone, as on the server.
            let under = try Self.descendants(of: itemId, in: db)
            let ids = [itemId] + under.map(\.id)
            var containers = under.filter { UnplayedCount.isContainer($0.itemType) }.map(\.id)
            for id in ids {
                let existing = try UserDataRecord.fetchOne(db, key: id)
                before.updateValue(existing, forKey: id)
                var record = existing ?? UserDataRecord(itemId: id, from: nil, updatedAt: Date())
                record.played = played
                // Marking something watched clears the resume position, or it
                // would reappear in Continue Watching having just been ticked off.
                if played || clearsHistory { record.playbackPositionTicks = 0 }
                if clearsHistory {
                    record.playCount = 0
                    record.lastPlayedDate = nil
                }
                record.updatedAt = Date()
                try record.save(db)
            }

            // The counts the cards actually draw from. A season's corner is not
            // its own `played` flag — it is how many episodes under it are
            // still unwatched — so a cascade that writes the flag and leaves
            // the count is a season that stays marked unwatched while every
            // episode under it ticks over. That was the bug.
            //
            // Recomputed rather than adjusted: the item itself, every container
            // under it, and every container above it, each counted from what is
            // now in the cache. Above matters as much as below — marking one
            // season watched finishes part of the show, and the series tile on
            // the home screen is drawn from the same number.
            if let record = try ItemRecord.fetchOne(db, key: itemId),
               UnplayedCount.isContainer(record.itemType) {
                containers.append(itemId)
            }
            containers.append(contentsOf: try Self.ancestors(of: itemId, in: db))
            for container in Set(containers) {
                try Self.recountUnplayed(container, in: db)
            }
            return before
        }
        // Every surface in the app writes watch state through here, so this one
        // line is what keeps Continue Watching honest everywhere. See
        // `LibraryChangeFeed`.
        LibraryChangeFeed.shared.note("watch state", itemId: itemId)
        return before ?? [:]
    }

    func applyLocalFavorite(itemId: String, favorite: Bool) async {
        try? await database.writer.write { db in
            var record = try UserDataRecord.fetchOne(db, key: itemId)
                ?? UserDataRecord(itemId: itemId, from: nil, updatedAt: Date())
            record.isFavorite = favorite
            record.updatedAt = Date()
            try record.save(db)
        }
        LibraryChangeFeed.shared.note("favourite", itemId: itemId)
    }

    // MARK: - Favourites and collections

    /// The years present, newest first, for the library filter.
    ///
    /// Carries the same exclusions as the grid it filters. Without them the list
    /// offered years that belonged to nothing you could see — a private library's
    /// only 1974 title put 1974 in the menu of a grid with no 1974 in it, which
    /// both dead-ends the filter and says the year is in the collection somewhere.
    public func years(libraryId: String? = nil) async throws -> [Int] {
        // Read before the block: `privacyFilter` is actor state and the read
        // closure is not on the actor. Skipped when a library is named, as
        // everywhere else — naming one is a deliberate visit.
        let privacy = libraryId == nil ? privacyFilter() : nil

        return try await database.writer.read { [serverId] db in
            var request = ItemRecord
                .filter(Column("serverId") == serverId)
                .filter(Column("productionYear") != nil)
                .filter(Column("extraType") == nil)
                .filter(sql: HiddenCollections.filterSQL)
            if let privacy { request = request.filter(sql: privacy) }
            if let libraryId { request = request.filter(Column("libraryId") == libraryId) }
            // DISTINCT in SQL rather than a Set in Swift: this pulled all 40,829
            // year values across to produce the 73 that differ.
            return try Int.fetchAll(
                db, request.select(Column("productionYear")).distinct()
            ).sorted(by: >)
        }
    }
}

// MARK: - Unwatched counts

extension LibraryRepository {

    /// Everything playable or holding something playable under an item. Extras are left
    /// alone, as on the server.
    static func descendants(of rootId: String, in db: Database) throws -> [ItemRecord] {
        var found: [ItemRecord] = []
        var frontier = [rootId]
        var seen: Set<String> = [rootId]
        while let parent = frontier.popLast() {
            let children = try ItemRecord
                .filter(Column("parentId") == parent || Column("seasonId") == parent || Column("seriesId") == parent)
                .filter(Column("extraType") == nil)
                .fetchAll(db)
                .filter { seen.insert($0.id).inserted }
            found += children
            frontier += children.map(\.id)
        }
        return found
    }

    /// The containers above an item: its season, then its series, and any
    /// folder chain above that.
    public static func ancestors(of itemId: String, in db: Database) throws -> [String] {
        var found: [String] = []
        var next = itemId
        // Bounded rather than `while true`: a cache with a cycle in it — a
        // folder that is somehow its own parent — would otherwise hang the
        // write, and no real tree is twenty deep.
        for _ in 0..<20 {
            guard let record = try ItemRecord.fetchOne(db, key: next) else { return found }
            let parent = record.seasonId ?? record.parentId ?? record.seriesId
            guard let parent, parent != next, !found.contains(parent) else { return found }
            if let above = try ItemRecord.fetchOne(db, key: parent),
               UnplayedCount.isContainer(above.itemType) {
                found.append(parent)
            }
            next = parent
        }
        return found
    }

    /// Counts what is unwatched under one container and writes it down.
    public static func recountUnplayed(_ containerId: String, in db: Database) throws {
        var unplayed = 0
        var frontier = [containerId]
        var seen: Set<String> = [containerId]
        while let parent = frontier.popLast() {
            let children = try ItemRecord
                .filter(Column("parentId") == parent
                    || Column("seasonId") == parent
                    || Column("seriesId") == parent)
                .fetchAll(db)
                .filter { seen.insert($0.id).inserted }
            for child in children {
                if UnplayedCount.counts(type: child.itemType, extraType: child.extraType) {
                    let data = try UserDataRecord.fetchOne(db, key: child.id)
                    if data?.played != true { unplayed += 1 }
                }
                frontier.append(child.id)
            }
        }
        var record = try UserDataRecord.fetchOne(db, key: containerId)
            ?? UserDataRecord(itemId: containerId, from: nil, updatedAt: Date())
        record.unplayedItemCount = unplayed
        record.updatedAt = Date()
        try record.save(db)
    }
}
