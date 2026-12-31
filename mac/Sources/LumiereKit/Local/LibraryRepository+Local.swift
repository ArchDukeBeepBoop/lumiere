import Foundation
import GRDB

/// Registering, rescanning and removing a folder from this Mac.
///
/// Writes into the same tables as everything else — see `LocalLibrary` for why —
/// under `serverId = "local"`, which is the one condition the Jellyfin sync has to
/// respect and does: every query it runs is scoped to the signed-in server's id.
public extension LibraryRepository {

    /// Adds a folder, or re-reads one already added, and returns what it found.
    ///
    /// Rescanning is a replace rather than a merge: rows under this library that
    /// the walk did not see are files that are no longer on disk, and leaving them
    /// is exactly the "deleted files still show up" problem the Jellyfin side
    /// already had to be fixed for. Watch state is keyed by item id and item ids
    /// are derived from paths, so a file that is still there keeps everything it
    /// had — see `LocalLibrary.id(for:)`.
    ///
    /// A folder that could not be read says nothing about its files: a drive that is not
    /// connected emptied the library. What was under it stays.
    @discardableResult
    func scanLocalFolder(at url: URL) async throws -> LocalScanSummary {
        let (libraryId, result, unread) = await DiskQueue.read {
            let id = LocalLibrary.libraryId(for: url.path)
            let result = LocalLibraryScanner(root: url, libraryId: id).scan()
            return (id, result, result.unreadable.map { LocalLibrary.canonicalPath($0) + "/" })
        }
        guard !result.unreadable.contains(url.path) else { throw LocalScanError.unreadable(url.lastPathComponent) }

        try await database.writer.write { db in
            try LibraryRecord(
                id: libraryId,
                serverId: LocalLibrary.serverId,
                name: url.lastPathComponent,
                // No collection type, which is what makes the shell browse it as a
                // folder tree rather than a grid of matched titles — exactly the
                // right shape, and the same one "3D" and "My Videos" already use.
                collectionType: nil,
                // After every Jellyfin library, so adding a folder never rearranges
                // the sidebar someone is used to.
                sortIndex: 1_000,
                itemCount: result.fileCount
            ).save(db)

            let seen = Set(result.records.map(\.id))
            for record in result.records { try record.save(db) }

            guard !result.isCutShort else { return }
            for row in try Row.fetchAll(db, sql: "SELECT id, path FROM item WHERE libraryId = ?", arguments: [libraryId]) {
                let (id, path): (String, String) = (row["id"], row["path"] ?? "")
                guard !seen.contains(id), !unread.contains(where: path.hasPrefix) else { continue }
                try db.execute(sql: "DELETE FROM item WHERE id = ?", arguments: [id])
            }
        }

        return LocalScanSummary(
            libraryId: libraryId,
            name: url.lastPathComponent,
            path: url.path,
            fileCount: result.fileCount,
            unreadable: result.unreadable
        )
    }

    /// Forgets a folder: its rows, its library entry, and the watch state that
    /// only ever described those rows.
    ///
    /// Nothing on disk is touched, and the dialog offering this says so. The watch
    /// state goes because it is meaningless without the items — a row in `userData`
    /// keyed to an item that no longer exists is invisible and permanent.
    func removeLocalLibrary(id libraryId: String) async throws {
        try await database.writer.write { db in
            try db.execute(
                sql: "DELETE FROM userData WHERE itemId IN "
                   + "(SELECT id FROM item WHERE libraryId = ?)",
                arguments: [libraryId]
            )
            try db.execute(sql: "DELETE FROM item WHERE libraryId = ?", arguments: [libraryId])
            try db.execute(sql: "DELETE FROM library WHERE id = ?", arguments: [libraryId])
        }
    }

    /// Every local folder currently registered.
    func localLibraries() async throws -> [LibraryRecord] {
        try await database.writer.read { db in
            try LibraryRecord
                .filter(Column("serverId") == LocalLibrary.serverId)
                // Opened files are bookkeeping, not a folder anyone added.
                .filter(![LocalLibrary.openedLibraryId, LocalLibrary.privateOpenedLibraryId].contains(Column("id")))
                .order(Column("name"))
                .fetchAll(db)
        }
    }

    /// The folder a local library was made from.
    ///
    /// Recovered from the rows rather than stored a second time. Every item under
    /// the library carries its own path, and the library id is a hash of the root,
    /// so the shortest path under it *is* the root or a direct child of it — and
    /// checking the hash tells the two apart with no ambiguity and nothing to keep
    /// in step.
    func localRootPath(libraryId: String) async throws -> String? {
        let paths: [String] = try await database.writer.read { db in
            try String.fetchAll(
                db,
                sql: "SELECT path FROM item WHERE libraryId = ? AND path IS NOT NULL "
                   + "ORDER BY length(path) ASC LIMIT 4",
                arguments: [libraryId]
            )
        }
        return await DiskQueue.read { Self.root(of: libraryId, above: paths) }
    }

    /// At most a few steps up: the shortest path in the library is the root or
    /// sits just inside it.
    private static func root(of libraryId: String, above paths: [String]) -> String? {
        for path in paths {
            var folder = path
            for _ in 0..<3 {
                folder = (folder as NSString).deletingLastPathComponent
                if LocalLibrary.libraryId(for: folder) == libraryId { return folder }
            }
        }
        return nil
    }

    /// The file behind a local item, if it is still there.
    ///
    /// Checked rather than trusted. An external drive that is not mounted leaves
    /// every path intact and every file gone, and a player that spins on a missing
    /// file explains nothing.
    /// Records a local file's length once the engine has read it.
    ///
    /// Opening a file never probes it, so the row has no runtime — and without
    /// one a file abandoned in its credits, or watched to the end, reopened on its
    /// last frame. Local rows only: a server row's runtime is the server's to set.
    func recordLocalRuntime(itemId: String, seconds: Double) async throws {
        guard LocalLibrary.isLocal(itemId: itemId), seconds > 0, let ticks = Ticks.from(seconds: seconds) else { return }
        try await database.writer.write { db in
            try db.execute(
                sql: "UPDATE item SET runTimeTicks = ? WHERE id = ?",
                arguments: [ticks, itemId]
            )
        }
    }

    func localFile(for itemId: String) async throws -> URL? {
        guard LocalLibrary.isLocal(itemId: itemId) else { return nil }
        let path: String? = try await database.writer.read { db in
            try String.fetchOne(
                db, sql: "SELECT path FROM item WHERE id = ?", arguments: [itemId]
            )
        }
        // A network stream opened by address: played as it is, nothing to check.
        if let path, path.contains("://"), let url = URL(string: path) { return url }
        guard let path, await DiskQueue.exists(path) else { return nil }
        return URL(fileURLWithPath: path, isDirectory: false)
    }
}

public enum LocalScanError: LocalizedError {
    case unreadable(String)

    public var errorDescription: String? {
        guard case .unreadable(let name) = self else { return nil }
        return "\(name) could not be read, so nothing was changed. Its drive may not be connected."
    }
}

public struct LocalScanSummary: Sendable {
    public let libraryId: String
    public let name: String
    public let path: String
    public let fileCount: Int
    public let unreadable: [String]
}
