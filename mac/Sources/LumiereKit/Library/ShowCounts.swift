import Foundation
import GRDB

/// How much of a show there is, and how much of it has been seen.
public struct ShowCounts: Sendable, Equatable {
    public let seasons: Int
    public let episodes: Int
    public let watched: Int

    public init(seasons: Int, episodes: Int, watched: Int) {
        self.seasons = seasons
        self.episodes = episodes
        self.watched = watched
    }

    public var left: Int { max(0, episodes - watched) }
    /// 0…1, how much of the tape has been wound on.
    public var share: Double { episodes > 0 ? min(1, Double(watched) / Double(episodes)) : 0 }

    /// The server's word that a show is finished wins over the cache's. Its count
    /// of what is left does not: that one includes specials, which are not counted here.
    public func following(_ entry: LibraryEntry) -> ShowCounts {
        guard entry.item.itemType == .series, entry.isPlayed else { return self }
        return ShowCounts(seasons: seasons, episodes: episodes, watched: episodes)
    }

    /// The card's facts, from the same figures as the rest of the card.
    public var line: String {
        let seasons = "\(seasons) season\(seasons == 1 ? "" : "s")"
        return left == 0 ? seasons : "\(seasons) · \(left.formatted()) unwatched"
    }
}

public extension LibraryRepository {
    /// Every named show's counts, in one read. Specials and bonus material are
    /// left out, and a show this room does not hold is not counted.
    func showCounts(showIds: [String]) async throws -> [String: ShowCounts] {
        guard !showIds.isEmpty else { return [:] }
        let allowed = await visible(try await entriesById(showIds)).map(\.id)
        guard !allowed.isEmpty else { return [:] }
        return try await database.writer.read { db in
            let rows = try Row.fetchAll(db, sql: """
                SELECT i.seriesId AS show, COUNT(*) AS episodes, SUM(COALESCE(u.played, 0)) AS watched,
                       COUNT(DISTINCT COALESCE(i.parentIndexNumber, 1)) AS seasons
                FROM item i LEFT JOIN userData u ON u.itemId = i.id
                WHERE i.seriesId IN (\(databaseQuestionMarks(count: allowed.count))) AND i.type = 'Episode'
                  AND i.extraType IS NULL AND COALESCE(i.parentIndexNumber, 1) <> 0
                GROUP BY i.seriesId
                """, arguments: StatementArguments(allowed))
            return rows.reduce(into: [:]) {
                $0[$1["show"]] = ShowCounts(seasons: $1["seasons"], episodes: $1["episodes"], watched: $1["watched"])
            }
        }
    }

    /// The first few titles in a collection, for its spines.
    func spines(collectionId: String, limit: Int) async throws -> [LibraryEntry] {
        try await serverChildrenPage(parentId: collectionId, limit: limit).entries
    }
}
