import Foundation
import GRDB

extension LibraryRepository {
    /// Stamps the library onto rows that arrived by some other route.
    ///
    /// Collection members, Next Up entries, similar titles and server search results
    /// are all cached without a libraryId, because only a library sync knows which
    /// library it is reading. Those rows were invisible to every grid *and* immune
    /// to the deletion sweep, which filters on libraryId — 3,267 of them on a real
    /// library, permanent whatever happened on the server. Anything a pass saw
    /// belongs to that library by definition.
    ///
    /// Chunked because SQLite has a bound-parameter limit, and a library sync sees
    /// tens of thousands of ids.
    func adoptOrphanedRows(seenIds: Set<String>, libraryId: String) async {
        guard !seenIds.isEmpty else { return }
        let ids = Array(seenIds)

        try? await database.writer.write { db in
            for chunk in stride(from: 0, to: ids.count, by: 500) {
                let slice = Array(ids[chunk..<min(chunk + 500, ids.count)])
                let placeholders = slice.map { _ in "?" }.joined(separator: ",")
                try db.execute(
                    sql: "UPDATE item SET libraryId = ? "
                       + "WHERE libraryId IS NULL AND id IN (\(placeholders))",
                    arguments: StatementArguments([libraryId] + slice)
                )
            }
        }
    }

    /// Deletes cached rows that no sync can reach and nothing reads.
    ///
    /// The sweep in `syncLibrary` matches on `libraryId`, so rows without one stay
    /// for good, mostly music, which is browsed live and cached only to join watch
    /// state. They turned up in search, Continue Watching and favourites as
    /// blank posters for files long gone.
    ///
    /// Kept: extras, which detail pages read offline; anything with history
    /// (played, starred, part-watched, downloaded, ranked in a collection, hidden);
    /// and rows cached in the last hour, which the music browser may be showing.
    ///
    /// Returns how many went, for the log.
    @discardableResult
    public func pruneUnreachableRows(cachedBefore cutoff: Date) async -> Int {
        (try? await database.writer.write { db in
            try db.execute(
                sql: """
                    DELETE FROM userData WHERE itemId IN (
                        SELECT id FROM item
                        WHERE libraryId IS NULL AND extraType IS NULL AND syncedAt < ?
                    )
                    AND played = 0 AND isFavorite = 0 AND playbackPositionTicks = 0
                    -- playCount belongs with the rest, and its absence was a hole
                    -- in the promise the comment above makes. Jellyfin's
                    -- "mark unwatched" zeroes `played` and the resume position but
                    -- leaves the count, so a row watched and later un-marked looked
                    -- exactly like one that was never touched — and was erased on
                    -- the next launch. Nine rows are in that state on this library.
                    AND playCount = 0
                    """,
                arguments: [cutoff]
            )
            try db.execute(
                sql: """
                    DELETE FROM item
                    WHERE libraryId IS NULL
                      AND extraType IS NULL
                      AND syncedAt < ?
                      AND id NOT IN (SELECT itemId FROM userData)
                      AND id NOT IN (SELECT itemId FROM download)
                      AND id NOT IN (SELECT itemId FROM collectionRank)
                      AND id NOT IN (SELECT itemId FROM hiddenShelfItem)
                    """,
                arguments: [cutoff]
            )
            return db.changesCount
        }) ?? 0
    }
}
