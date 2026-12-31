import Foundation
import GRDB

/// Searching folder mode: the files under where you are, at any depth.
///
/// The folder filter used to narrow only the folder on screen, so a clip three
/// folders down could not be found without opening each one (2026-12-14). This
/// reads the local cache — every file's path is there — so it answers as you type,
/// offline, and puts nothing on the server.
public extension LibraryRepository {
    /// The most a search returns. Past this, the term is too loose to be useful,
    /// and a wall of hundreds of decodes would cost what the grids are built to avoid.
    static let folderSearchLimit = 300

    /// Files (never folders) under `folderId` — or the whole library when it is
    /// nil — whose file name or title contains `term`, in file-name order.
    ///
    /// The folder is found the way `folderChildren` finds it: a synthetic folder's
    /// id is its path; a real one's path is read from its row.
    func filesBelow(libraryId: String, folderId: String?, matching term: String) async throws -> [LibraryEntry] {
        let needle = term.trimmingCharacters(in: .whitespaces)
        guard !needle.isEmpty else { return [] }
        let like = "%" + needle.replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "%", with: "\\%")
            .replacingOccurrences(of: "_", with: "\\_") + "%"
        let found: [LibraryEntry] = try await database.writer.read { db in
            var request = ItemRecord
                .filter(Column("isFolder") == false)
                .filter(sql: "(item.path LIKE ? ESCAPE '\\' OR item.name LIKE ? ESCAPE '\\')", arguments: [like, like])
            if let folderId {
                let folder = folderId.hasPrefix("/")
                    ? folderId
                    : try ItemRecord.fetchOne(db, key: folderId)?.path
                guard let folder, !folder.isEmpty else { return [] }
                let base = folder.hasSuffix("/") ? String(folder.dropLast()) : folder
                // A range, not LIKE: these paths are full of brackets. See folderChildren.
                // One library's rows: a file opened from Finder has another of its own.
                request = request.filter(Column("path") >= base + "/" && Column("path") < base + "0" && Column("libraryId") == libraryId)
            } else {
                request = request.filter(Column("libraryId") == libraryId)
            }
            return try LibraryEntry.fetchAll(db, request.including(optional: ItemRecord.userDataAssociation)
                .limit(Self.folderSearchLimit * 4))
        }
        // The path matched anywhere in SQL, folder names included; what was asked
        // for is a file whose own name or title holds the term.
        return found
            .filter { Self.folderSearchMatches($0, needle) }
            .sorted { Self.fileName($0).localizedStandardCompare(Self.fileName($1)) == .orderedAscending }
            .prefix(Self.folderSearchLimit)
            .map { $0 }
    }

    static func folderSearchMatches(_ entry: LibraryEntry, _ needle: String) -> Bool {
        fileName(entry).localizedCaseInsensitiveContains(needle)
            || entry.item.name.localizedCaseInsensitiveContains(needle)
    }

    private static func fileName(_ entry: LibraryEntry) -> String {
        entry.item.path.map { ($0 as NSString).lastPathComponent } ?? entry.item.name
    }

    /// Every video in a folder, at any depth.
    func filesBelow(libraryId: String, folderId: String) async throws -> [LibraryEntry] {
        try await database.writer.read { db in
            let path = folderId.hasPrefix("/") ? folderId : try ItemRecord.fetchOne(db, key: folderId)?.path
            guard var base = path, !base.isEmpty else { return [] }
            if base.hasSuffix("/") { base.removeLast() }
            // A range, not LIKE: these paths are full of brackets.
            return try LibraryEntry.fetchAll(db, ItemRecord
                .filter(Column("libraryId") == libraryId && Column("isFolder") == false && Column("extraType") == nil
                    && Column("path") >= base + "/" && Column("path") < base + "0")
                .including(optional: ItemRecord.userDataAssociation))
        }
    }
}
