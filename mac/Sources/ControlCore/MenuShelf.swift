import Foundation
import SQLite3

/// Continue Watching for the menu, read from the server's database so that it is there with
/// the client closed, and right after an evening on the TV.
///
/// A menu bar is the most public place on the Mac. A title is named only when it is known not
/// to be private: anything that cannot be told, the list of private libraries included, leaves
/// the shelf empty.
public enum MenuShelf {
    public struct Title: Equatable, Sendable, Identifiable {
        public let id: String
        public let name: String
        /// "S2 E5 · The Tide Turns" for an episode, nil for a film.
        public let detail: String?
        public let progress: Double
        public let minutesLeft: Int

        public init(id: String, name: String, detail: String?, progress: Double, minutesLeft: Int) {
            (self.id, self.name, self.detail) = (id, name, detail)
            (self.progress, self.minutesLeft) = (progress, minutesLeft)
        }
    }

    /// - Parameters:
    ///   - client: the app's own database, which knows what was taken off the shelves.
    ///   - alsoPrivate: the libraries the app holds private, whatever the server says.
    ///   - finishedAt: how far through counts as watched. See `LibraryEntry.resumeCutoff`.
    /// - Returns: nil when either database gave no answer; the menu keeps what it had.
    public static func read(server: URL, client: URL, alsoPrivate: Set<String>, finishedAt: Double,
                            limit: Int = 3) -> [Title]? {
        guard let db = LibraryStats.reader(server) else { return nil }
        defer { sqlite3_close(db) }
        guard let hidden = privateFolders(db, alsoPrivate: alsoPrivate), let removed = removed(client) else { return nil }
        let private_ = hidden.isEmpty ? "" : " AND i.library_id NOT IN (\(hidden.map { "'\($0)'" }.joined(separator: ",")))"
        guard let rows = rows(db, """
            SELECT i.id, i.name, COALESCE(i.series_id, ''), COALESCE(i.series_name, ''),
                   COALESCE(i.parent_index_number, ''), COALESCE(i.index_number, ''),
                   u.position_ticks, i.runtime_ticks
            FROM user_data u JOIN item i ON i.id = u.item_id
            WHERE u.played = 0 AND u.position_ticks > 0 AND i.runtime_ticks > 0
              AND i.type IN ('Movie', 'Episode', 'Video') AND i.extra_type IS NULL
              AND i.library_id IS NOT NULL\(private_)
            ORDER BY u.last_played DESC LIMIT 200
            """, columns: 8) else { return nil }
        var seen = Set<String>(), out: [Title] = []
        for row in rows where out.count < limit {
            guard let position = Double(row[6]), let length = Double(row[7]), position < length * finishedAt,
                  !removed.contains(row[0]), !removed.contains(row[2]) else { continue }
            // One row a show: the episode watched last.
            guard row[2].isEmpty || seen.insert(row[2]).inserted else { continue }
            let number = row[5].isEmpty ? "" : row[4].isEmpty ? "Episode \(row[5])" : "S\(row[4]) E\(row[5])"
            let isEpisode = !row[3].isEmpty
            out.append(Title(
                id: row[0], name: isEpisode ? row[3] : row[1],
                detail: isEpisode ? [number, row[1]].filter { !$0.isEmpty }.joined(separator: " · ") : nil,
                progress: position / length, minutesLeft: max(1, Int((length - position) / 600_000_000))))
        }
        return out
    }

    /// Nil when it cannot be told which folders are private.
    private static func privateFolders(_ db: OpaquePointer?, alsoPrivate: Set<String>) -> Set<String>? {
        guard let said = rows(db, "SELECT value FROM meta WHERE key = 'private_libraries'", columns: 1),
              let folders = rows(db, "SELECT view_id, folder_id FROM library_folder", columns: 2) else { return nil }
        let views = Set((said.first?.first ?? "").split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) })
            .union(alsoPrivate).filter { !$0.isEmpty }
        // A private library whose folders are not known could not be left out.
        guard views.isSubset(of: folders.map { $0[0] }) else { return nil }
        let hidden = Set(folders.filter { views.contains($0[0]) }.map { $0[1] })
        return hidden.allSatisfy { $0.allSatisfy(\.isHexDigit) } ? hidden : nil
    }

    private static func removed(_ client: URL) -> Set<String>? {
        // No client database: nobody has taken anything off a shelf on this Mac.
        guard FileManager.default.fileExists(atPath: client.path) else { return [] }
        guard let db = LibraryStats.reader(client) else { return nil }
        defer { sqlite3_close(db) }
        return rows(db, "SELECT itemId FROM hiddenShelfItem", columns: 1).map { Set($0.map { $0[0] }) }
    }

    /// Nil when the question could not be asked, or was cut short.
    private static func rows(_ db: OpaquePointer?, _ sql: String, columns: Int32) -> [[String]]? {
        var stmt: OpaquePointer?
        guard sqlite3_prepare_v2(db, sql, -1, &stmt, nil) == SQLITE_OK else { return nil }
        defer { sqlite3_finalize(stmt) }
        var out: [[String]] = []
        while true {
            switch sqlite3_step(stmt) {
            case SQLITE_ROW:
                out.append((0..<columns).map { sqlite3_column_text(stmt, $0).map { String(cString: $0) } ?? "" })
            case SQLITE_DONE: return out
            default: return nil
            }
        }
    }
}
