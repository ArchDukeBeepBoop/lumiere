import Foundation
import GRDB

/// A watched tick or a favourite the server has not heard about yet.
public struct WriteOutboxRecord: Codable, Sendable, FetchableRecord, PersistableRecord {
    public static let databaseTableName = "writeOutbox"
    public enum Kind: String, Codable, Sendable { case played, favorite }

    public var itemId: String
    public var kind: Kind
    public var value: Bool
    public var recordedAt: Date
}

public extension LibraryRepository {
    /// Keeps a change made while the server was away, to send on reconnection. A watched
    /// tick replaces what was waiting for that title and everything under it.
    @discardableResult
    func enqueueWrite(itemId: String, kind: WriteOutboxRecord.Kind, value: Bool) async -> WriteOutboxRecord {
        let record = WriteOutboxRecord(itemId: itemId, kind: kind, value: value, recordedAt: Date())
        try? await database.writer.write { db in
            if kind == .played { try Self.forgetWaitingWatches(under: itemId, by: record.recordedAt, in: db) }
            try record.save(db)
        }
        return record
    }

    /// The server has just taken a newer answer, so an older one must not follow it.
    func settleWrite(itemId: String, kind: WriteOutboxRecord.Kind, by moment: Date) async {
        try? await database.writer.write { db in
            switch kind {
            case .played: try Self.forgetWaitingWatches(under: itemId, by: moment, in: db)
            case .favorite:
                try db.execute(sql: "DELETE FROM writeOutbox WHERE itemId = ? AND kind = 'favorite' AND recordedAt <= ?",
                               arguments: [itemId, moment])
            }
        }
    }

    /// Whether a tick for this title is still waiting to be sent.
    func hasWaitingTick(itemId: String) async -> Bool {
        (try? await database.writer.read { db in
            try Bool.fetchOne(db, sql: "SELECT EXISTS (SELECT 1 FROM writeOutbox WHERE itemId = ? AND kind = 'played')",
                              arguments: [itemId])
        }) ?? false
    }

    private static func forgetWaitingWatches(under itemId: String, by moment: Date, in db: Database) throws {
        for id in try [itemId] + descendants(of: itemId, in: db).map(\.id) {
            try db.execute(sql: "DELETE FROM playbackOutbox WHERE itemId = ? AND recordedAt <= ?", arguments: [id, moment])
            try db.execute(sql: "DELETE FROM writeOutbox WHERE itemId = ? AND kind = 'played' AND recordedAt <= ?",
                           arguments: [id, moment])
        }
    }

    func pendingWrites() async -> [WriteOutboxRecord] {
        (try? await database.writer.read { db in
            try WriteOutboxRecord.order(Column("recordedAt")).fetchAll(db)
        }) ?? []
    }

    func clearPendingWrite(_ record: WriteOutboxRecord) async {
        try? await database.writer.write { db in
            // Only if it has not been changed again since it was read.
            try db.execute(sql: "DELETE FROM writeOutbox WHERE itemId = ? AND kind = ? AND recordedAt = ?",
                           arguments: [record.itemId, record.kind.rawValue, record.recordedAt])
        }
    }
}
