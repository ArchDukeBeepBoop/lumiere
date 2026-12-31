import Foundation
import GRDB

/// Keeping each series' "newest episode" date current.
///
/// See the `v18_content_date` migration for why this is a stored column. In short:
/// Jellyfin stamps a Series row with when its *folder* was scanned, so a library
/// rescan makes every show in it look newly added while the episodes inside are
/// years old — and a Latest shelf ranked on that shows six shows from a rescan and
/// stops changing. Ranking a series by its newest episode is what "latest" means on
/// a TV library, and the correlated subquery that would compute it per sort did not
/// finish in five minutes over 45,000 rows.
extension LibraryRepository {

    /// Recomputes `contentDate` for the series of one library.
    ///
    /// Run at the end of that library's sync, where it is one indexed lookup per
    /// series — 737 of them here — rather than one per row being sorted.
    ///
    /// Only series are touched. Every other row's content date is its own creation
    /// date, written when the row is saved, and a film has nothing under it that
    /// could be newer than itself.
    public func refreshContentDates(libraryId: String) async throws {
        try await database.writer.write { db in
            try Self.refreshShowDates(where: "libraryId = ?", [libraryId], in: db)
        }
    }

    /// The same for the shows the change feed touched. Without it a show with a
    /// new episode kept its old place in Latest until the next pass.
    static func refreshShowDates(of shows: [String], in db: Database) throws {
        let ids = Array(Set(shows))
        for start in stride(from: 0, to: ids.count, by: 400) {
            let some = Array(ids[start..<min(start + 400, ids.count)])
            try refreshShowDates(where: "id IN (\(some.map { _ in "?" }.joined(separator: ",")))",
                                 StatementArguments(some), in: db)
        }
    }

    static func refreshEveryShowDate(in db: Database) throws {
        try refreshShowDates(where: "TRUE", [], in: db)
    }

    /// Only the shows whose dates are wrong: SQLite writes every row an UPDATE
    /// names, whether or not the value is new.
    private static func refreshShowDates(where scope: String, _ arguments: StatementArguments, in db: Database) throws {
        let newest = """
            COALESCE((SELECT max(e.dateCreated) FROM item e WHERE e.seriesId = item.id AND e.type = 'Episode'), dateCreated)
            """
        try db.execute(sql: "UPDATE item SET contentDate = \(newest) WHERE type = 'Series' AND contentDate IS NOT \(newest) AND \(scope)",
                       arguments: arguments)
        try db.execute(sql: "\(releaseDateSQL) AND releaseDate IS NOT \(releaseDateValue) AND \(scope)", arguments: arguments)
    }

    /// A show's release date: its premiere, or — 311 shows here had none from the
    /// server, this season's anime most of all — its first episode's air date.
    /// They sorted as undated, and in an anime library headed the grid as
    /// "Release date unknown" (2026-12-19).
    static let releaseDateSQL = "UPDATE item SET releaseDate = \(releaseDateValue) WHERE type = 'Series'"
    private static let releaseDateValue = """
        COALESCE(premiereDate, (SELECT min(e.premiereDate) FROM item e WHERE e.seriesId = item.id AND e.type = 'Episode'))
        """
}
