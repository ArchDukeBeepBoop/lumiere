import Foundation
import GRDB

/// Where you are in a file on this Mac.
public struct FilePlace: Equatable, Sendable {
    public let itemId: String
    /// The library's name for it, where the server has this file.
    public let title: String?
    public let isWatched: Bool
    public let seconds: Double
    /// 0–1, nil where the length is not known yet.
    public let fraction: Double?

    public init(itemId: String, title: String? = nil, isWatched: Bool = false, seconds: Double = 0, fraction: Double? = nil) {
        self.itemId = itemId
        self.title = title
        self.isWatched = isWatched
        self.seconds = seconds
        self.fraction = fraction
    }

    public var isStarted: Bool { !isWatched && seconds > 0 }
}

public extension LibraryRepository {
    /// The place reached in each of these files, by the file's own row or by
    /// the library title it is. Files never opened are absent.
    func filePlaces(for urls: [URL]) async throws -> [URL: FilePlace] {
        let files = urls.filter(\.isFileURL)
        // A file's id follows its links, which asks the disk about each one.
        let byId = await DiskQueue.read {
            Dictionary(files.map { (LocalLibrary.id(for: $0.path), $0) }, uniquingKeysWith: { a, _ in a })
        }
        let byPath = Dictionary(files.map { ($0.path, $0) }, uniquingKeysWith: { a, _ in a })
        let privacy = privacyFilter()
        let server = serverId
        return try await database.writer.read { db in
            var found: [URL: FilePlace] = [:]
            func read(_ keys: [String], column: String, extra: String, url: (Row) -> URL?) throws {
                for start in stride(from: 0, to: keys.count, by: 400) {
                    let some = Array(keys[start..<min(start + 400, keys.count)])
                    let marks = databaseQuestionMarks(count: some.count)
                    for row in try Row.fetchAll(db, sql: """
                        SELECT item.id, item.name, item.seriesName, item.path, item.serverId, item.runTimeTicks,
                               u.played, u.playbackPositionTicks
                        FROM item LEFT JOIN userData u ON u.itemId = item.id
                        WHERE item.\(column) IN (\(marks)) AND item.isFolder = 0 \(extra)
                        """, arguments: StatementArguments(some)) {
                        guard let url = url(row) else { continue }
                        let local = (row["serverId"] as String?) == LocalLibrary.serverId
                        let ticks = Double((row["playbackPositionTicks"] as Int64?) ?? 0)
                        let length = Double((row["runTimeTicks"] as Int64?) ?? 0)
                        let name: String = row["name"]
                        found[url] = FilePlace(
                            itemId: row["id"],
                            title: local ? nil : (row["seriesName"] as String?).map { "\($0) · \(name)" } ?? name,
                            isWatched: (row["played"] as Bool?) ?? false,
                            seconds: ticks / 10_000_000,
                            fraction: ticks > 0 && length > 0 ? min(1, ticks / length) : nil)
                    }
                }
            }
            try read(Array(byId.keys), column: "id", extra: "") { byId[$0["id"]] }
            // The library's answer last: a file the server has plays as its title.
            let visible = "AND item.serverId = '\(server.replacingOccurrences(of: "'", with: "''"))'"
                + (privacy.map { " AND \($0)" } ?? "")
            try read(Array(byPath.keys), column: "path", extra: visible) { byPath[$0["path"]] }
            return found
        }
    }

    /// The names directly inside a folder that hold only a private library's files, so
    /// browsing with the room closed does not name them. Empty with the room open.
    func privateNames(in folder: URL) async throws -> Set<String> {
        let ids = try await everyPrivateLibrary()
        guard roomLibraryIds.isEmpty, !ids.isEmpty else { return [] }
        let hidden = Self.inLibraries(ids)
        let root = folder.path.hasSuffix("/") ? folder.path : folder.path + "/"
        return try await database.writer.read { db in
            var seen: [String: Bool] = [:]
            // Rows written for opened files say nothing here. See `PrivateFiles`.
            let rows = try Row.fetchCursor(db, sql: """
                SELECT item.path AS path, NOT \(hidden) AS shown FROM item WHERE item.path >= ? AND item.path < ?
                AND COALESCE(item.libraryId, '') NOT IN (?, ?)
                """, arguments: [root, String(root.dropLast()) + "0", LocalLibrary.openedLibraryId, LocalLibrary.privateOpenedLibraryId])
            while let row = try rows.next() {
                let path: String = row["path"]
                let name = String(path.dropFirst(root.count).prefix { $0 != "/" })
                let shown: Bool = row["shown"]
                seen[name] = (seen[name] ?? false) || shown
            }
            return Set(seen.filter { !$0.value }.keys)
        }
    }

    /// Drops what is in a private library from files found by a search or kept in a
    /// list. Everything stays with the room open.
    func withoutPrivateFiles(_ items: [BrowseItem]) async throws -> [BrowseItem] {
        guard roomLibraryIds.isEmpty else { return items }
        let hidden = try await privateFiles(among: items.map(\.url))
        return hidden.isEmpty ? items : items.filter { !hidden.contains($0.url) }
    }
}
