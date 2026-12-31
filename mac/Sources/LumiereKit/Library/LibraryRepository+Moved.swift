import Foundation
import GRDB

/// What the server moved: each file or folder, from where to where.
public struct MovedItems: Decodable, Sendable {
    public struct Move: Decodable, Sendable {
        public let From: String, To: String
        public init(From: String, To: String) { self.From = From; self.To = To }
    }
    public let Moved: Int
    /// The folder's id, empty for one the server has no row for.
    public let Into: String?
    public let Moves: [Move]?
    /// The library has followed already. Otherwise a scan has to.
    public let Settled: Bool?
}

public extension LibraryRepository {

    /// Puts a move in the cache at once. The server's scan says the same a little later, but the
    /// page went on showing the file in its old folder until then, as if nothing had moved.
    ///
    /// Returns the parents the moved rows had, which is what undoing it needs.
    @discardableResult
    func noteMoved(_ moves: [MovedItems.Move], into folder: String?,
                   parents: [String: String?] = [:]) async throws -> [String: String?] {
        try await database.writer.write { db in
            var before: [String: String?] = [:]
            for move in moves {
                // By its path where the folder's id was not said: each move may go somewhere else.
                let above = (move.To as NSString).deletingLastPathComponent
                let into = try folder ?? String.fetchOne(db, sql: "SELECT id FROM item WHERE path = ? AND isFolder AND serverId <> ?",
                                                         arguments: [above, LocalLibrary.serverId])
                for row in try ItemRecord.filter(Column("path") == move.From && Column("serverId") != LocalLibrary.serverId).fetchAll(db) {
                    before[row.id] = row.parentId
                    // An episode belongs to its season wherever its file is; the scan decides that.
                    let follows = [.folder, .video, .movie, .series].contains(row.itemType)
                    let parent = parents[row.id] ?? (follows ? into.flatMap { $0.isEmpty ? nil : $0 } : nil) ?? row.parentId
                    try db.execute(sql: "UPDATE item SET parentId = ? WHERE id = ? AND parentId IS NOT ?",
                                   arguments: [parent, row.id, parent])
                }
                for (table, own) in [("item", "serverId <> 'local' AND"), ("itemVersion", "")] {
                    // Itself and everything below it. The range is explained in `folderChildren`.
                    try db.execute(
                        sql: """
                            UPDATE \(table) SET path = ? || substr(path, ?)
                            WHERE \(own) (path = ? OR (path >= ? AND path < ?))
                            """,
                        arguments: [move.To, move.From.unicodeScalars.count + 1,
                                    move.From, move.From + "/", move.From + "0"])
                }
            }
            return before
        }
    }
}
