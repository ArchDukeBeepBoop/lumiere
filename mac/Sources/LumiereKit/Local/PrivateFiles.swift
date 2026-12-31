import Foundation
import GRDB

/// Whose a file on this Mac is: a private library's, or anyone's.
///
/// The library says. Its rows for the file itself decide; without any, the nearest
/// folder on the way up that holds a file it knows does, and is private when every
/// one of them is. So a new file beside private ones is private before the server
/// has read it.
///
/// Rows written for opened files have no say, as they follow this answer. They did
/// have one: a private file opened from Finder counted as proof that it was an
/// ordinary one, and History, Random and On This Computer named 438 of them with the
/// room closed (2026-12-27).
struct PrivateFiles {
    private let hidden: String
    private let known: String
    private var folders: [String: Bool?] = [:]

    init(privateIds: Set<String>) {
        hidden = LibraryRepository.inLibraries(privateIds)
        known = "COALESCE(item.libraryId, '') NOT IN ('\(LocalLibrary.openedLibraryId)', '\(LocalLibrary.privateOpenedLibraryId)')"
    }

    mutating func contains(_ path: String, _ db: Database) throws -> Bool {
        if let own = try verdict("item.path = ?", [path], db) { return own }
        // The path itself first: a search finds folders too.
        var folder: String? = path
        while let here = folder {
            let answer: Bool?
            if let kept = folders[here] {
                answer = kept
            } else {
                // Everything below it: "/" is followed by "0".
                answer = try verdict("item.path >= ? AND item.path < ?", [here + "/", here + "0"], db)
                folders[here] = .some(answer)
            }
            if let answer { return answer }
            folder = Self.folder(above: here)
        }
        return false
    }

    /// Private, not private, or nil where the library knows nothing. The open row is
    /// looked for first: a folder holding both is an ordinary one.
    private func verdict(_ place: String, _ arguments: StatementArguments, _ db: Database) throws -> Bool? {
        func any(_ rule: String) throws -> Bool {
            try Bool.fetchOne(db, sql: "SELECT EXISTS(SELECT 1 FROM item WHERE \(place) AND \(known) AND \(rule))",
                              arguments: arguments) ?? false
        }
        if try any("NOT \(hidden)") { return false }
        return try any(hidden) ? true : nil
    }

    /// The folder holding this, up to a drive or what is in the home folder: past
    /// those, one private library would claim every file on the Mac.
    static func folder(above path: String, home: String = NSHomeDirectory()) -> String? {
        guard let slash = path.lastIndex(of: "/"), slash != path.startIndex else { return nil }
        let folder = String(path[..<slash])
        return [home, "/Users", "/Volumes"].contains(folder) ? nil : folder
    }
}

public extension LibraryRepository {
    /// Every private library, whichever room is open. Until the server has said which they
    /// are, any of them may be.
    func everyPrivateLibrary() async throws -> Set<String> {
        guard privateListIsUnknown else { return privateLibraryIds.union(roomLibraryIds) }
        return try await database.writer.read { try String.fetchSet($0, sql: "SELECT id FROM library") }
    }

    /// Which of these files are a private library's, whichever room is open.
    func privateFiles(among urls: [URL]) async throws -> Set<URL> {
        let ids = try await everyPrivateLibrary()
        guard !ids.isEmpty else { return [] }
        return try await database.writer.read { db in
            var files = PrivateFiles(privateIds: ids)
            return try Set(urls.filter { try $0.isFileURL && files.contains($0.path, db) })
        }
    }

    /// Whether anything outside the room may name this file. An unreadable cache is no
    /// answer, and no answer names nothing.
    func mayName(file url: URL) async -> Bool {
        guard let found = try? await privateFiles(among: [url]) else { return false }
        return found.isEmpty
    }

    /// Whether this title is a private library's, by its own row or its show's. Unknown
    /// counts as private: what asks is Control Center.
    func isPrivateTitle(_ id: String) async -> Bool {
        guard !privateListIsUnknown, let ids = try? await everyPrivateLibrary() else { return true }
        guard !ids.isEmpty else { return false }
        let hidden = Self.inLibraries(ids.union([LocalLibrary.privateOpenedLibraryId]))
        let isOpen = (try? await database.writer.read { db in
            try Bool.fetchOne(db, sql: "SELECT NOT \(hidden) FROM item WHERE id = ?", arguments: [id]) ?? false
        }) ?? false
        return !isOpen
    }

    /// Puts every opened file's row under the library that says whose it is. At launch,
    /// when what is private changes and after a sync: any of them can change the answer.
    @discardableResult
    func sortOpenedFiles() async throws -> Int {
        let ids = try await everyPrivateLibrary()
        let moves = try await database.writer.read { try Self.openedFilesToMove($0, privateIds: ids).count }
        guard moves > 0 else { return 0 }
        try await database.writer.write { try Self.sortOpenedFiles($0, privateIds: ids) }
        return moves
    }

    /// The same, within a write that adds rows: one is never ordinary, even for a moment.
    internal static func sortOpenedFiles(_ db: Database, privateIds: Set<String>) throws {
        for move in try openedFilesToMove(db, privateIds: privateIds) {
            try db.execute(sql: "UPDATE item SET libraryId = ? WHERE id = ?", arguments: [move.library, move.id])
        }
    }

    private static func openedFilesToMove(_ db: Database, privateIds: Set<String>) throws -> [(id: String, library: String)] {
        let rows = try Row.fetchAll(db, sql: "SELECT id, path, parentId, libraryId FROM item WHERE libraryId IN (?, ?)",
                                    arguments: [LocalLibrary.openedLibraryId, LocalLibrary.privateOpenedLibraryId])
        var files = PrivateFiles(privateIds: privateIds)
        var hidden = Set<String>()
        for row in rows where !privateIds.isEmpty {
            guard let path: String = row["path"], try files.contains(filePath(path), db) else { continue }
            hidden.insert(row["id"])
            // A playlist has no file of its own, and is named after what is in it.
            if path.contains("://"), let list: String = row["parentId"] { hidden.insert(list) }
        }
        return rows.compactMap { row in
            let library = hidden.contains(row["id"]) ? LocalLibrary.privateOpenedLibraryId : LocalLibrary.openedLibraryId
            return library == row["libraryId"] ? nil : (row["id"], library)
        }
    }

    /// A row's path as a path on disk: a playlist's entries keep theirs as addresses.
    private static func filePath(_ path: String) -> String {
        guard path.hasPrefix("file://"), let url = URL(string: path) else { return path }
        return url.path
    }
}
