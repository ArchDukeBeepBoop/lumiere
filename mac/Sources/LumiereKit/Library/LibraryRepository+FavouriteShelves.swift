import Foundation
import GRDB

/// The shelves that open the Favourites page (2026-12-21). The page was one
/// A–Z wall, with the same answer every visit; these make it worth coming back.
public struct FavouriteShelves: Sendable {
    /// Starred shows partway through and starred films started, newest first.
    public var keepGoing: [LibraryEntry] = []
    /// Starred episodes and videos: stills, not posters.
    public var moments: [LibraryEntry] = []
    /// Starred and never started, in an order that changes each day.
    public var waiting: [LibraryEntry] = []
    public init() {}
}

extension LibraryRepository {
    /// Favourites is a top-level destination reached from the sidebar, so it is
    /// exactly the "read nobody named a library for" that privacy exists to cover.
    /// Both this and the count below leaked until an audit found them.
    public func favouriteEntries(
        limit: Int = 60, offset: Int = 0,
        /// The Favourites wall asks for titles only (2026-12-21): starred
        /// episodes and videos have a shelf of their own. Empty means every kind.
        types: [String] = [], sort: Sort = .title
    ) async throws -> [LibraryEntry] {
        let privacy = privacyFilter()
        return try await database.writer.read { [serverId] db in
            let key = Column(sort.column)
            var request = ItemRecord
                .filter(Column("serverId") == serverId)
                .including(required: ItemRecord.userDataAssociation)
                .joining(required: ItemRecord.userDataAssociation
                    .filter(Column("isFavorite") == true))
                .order(sort.defaultDescending ? key.desc : key.asc, Column("sortName"))
                .limit(limit, offset: offset)
            if !types.isEmpty { request = request.filter(types.contains(Column("type"))) }
            if let privacy { request = request.filter(sql: privacy) }
            return try LibraryEntry.fetchAll(db, request)
        }
    }

    /// How many favourites there are, for the pager and the count.
    public func favouriteCount(types: [String] = []) async throws -> Int {
        let privacy = privacyFilter()
        return try await database.writer.read { [serverId] db in
            var request = ItemRecord
                .filter(Column("serverId") == serverId)
            if !types.isEmpty { request = request.filter(types.contains(Column("type"))) }
            request = request
                .joining(required: ItemRecord.userDataAssociation
                    .filter(Column("isFavorite") == true))
            // The count leaks as surely as the grid: it says how many private
            // items are starred even when none of them is drawn.
            if let privacy { request = request.filter(sql: privacy) }
            return try request.fetchCount(db)
        }
    }
}

public extension LibraryRepository {
    func favouriteShelves(day: Int, length: Int = 20) async throws -> FavouriteShelves {
        let privacy = privacyFilter().map { " AND \($0)" } ?? ""
        let serverId = self.serverId
        let (keep, moments, waiting) = try await database.writer.read { db -> ([String], [String], [String]) in
            let starred = "item.serverId = ? AND u.isFavorite = 1" + privacy
            let keep = try String.fetchAll(db, sql: """
                SELECT item.id FROM item JOIN userData u ON u.itemId = item.id
                LEFT JOIN (SELECT e.seriesId, MAX(eu.lastPlayedDate) AS last FROM item e
                           JOIN userData eu ON eu.itemId = e.id
                           WHERE e.type = 'Episode' AND eu.lastPlayedDate IS NOT NULL GROUP BY e.seriesId) w
                       ON w.seriesId = item.id
                WHERE \(starred) AND (
                    (item.type = 'Series' AND w.last IS NOT NULL AND COALESCE(u.unplayedItemCount, 1) > 0)
                 OR (item.type IN ('Movie', 'Video') AND u.playbackPositionTicks > 0 AND u.played = 0))
                ORDER BY COALESCE(w.last, u.lastPlayedDate) DESC LIMIT ?
                """, arguments: [serverId, length])
            let moments = try String.fetchAll(db, sql: """
                SELECT item.id FROM item JOIN userData u ON u.itemId = item.id
                WHERE \(starred) AND item.type IN ('Episode', 'Video')
                ORDER BY item.seriesName, item.parentIndexNumber, item.indexNumber, item.sortName LIMIT 60
                """, arguments: [serverId])
            let waiting = try String.fetchAll(db, sql: """
                SELECT item.id FROM item JOIN userData u ON u.itemId = item.id
                WHERE \(starred) AND item.type IN ('Series', 'Movie')
                  AND u.played = 0 AND u.playbackPositionTicks = 0 AND u.lastPlayedDate IS NULL
                  AND NOT EXISTS (SELECT 1 FROM item e JOIN userData eu ON eu.itemId = e.id
                                  WHERE e.seriesId = item.id AND eu.lastPlayedDate IS NOT NULL)
                """, arguments: [serverId])
            return (keep, moments, waiting)
        }
        var shelves = FavouriteShelves()
        shelves.keepGoing = await visible(try await entriesById(keep))
        shelves.moments = await visible(try await entriesById(moments))
        let picked = Array(DailyOrder.shuffled(waiting, day: day).prefix(length))
        shelves.waiting = await visible(try await entriesById(picked))
        return shelves
    }
}

/// The same order all day, a different one tomorrow. Pure: a seeded shuffle.
public enum DailyOrder {
    public static func day(_ date: Date, calendar: Calendar = .current) -> Int {
        calendar.ordinality(of: .day, in: .era, for: date) ?? 0
    }

    public static func shuffled(_ ids: [String], day: Int) -> [String] {
        var state = UInt64(truncatingIfNeeded: day) &* 0x9E37_79B9_7F4A_7C15 | 1
        func next() -> UInt64 {
            state ^= state << 13; state ^= state >> 7; state ^= state << 17
            return state
        }
        var out = ids.sorted()
        guard out.count > 1 else { return out }
        for i in stride(from: out.count - 1, to: 0, by: -1) {
            out.swapAt(i, Int(next() % UInt64(i + 1)))
        }
        return out
    }
}
