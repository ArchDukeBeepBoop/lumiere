import Foundation
import GRDB

/// The local library cache.
///
/// This exists so browsing is instant and offline-tolerant: the grid reads from
/// SQLite, never from the network, and a background sync reconciles it. It also
/// makes the memory budget achievable — a windowed SQL query returns 60 rows for
/// a 5,000-item library, where holding the server's JSON would not.
///
/// Watch state is authoritative on the server, never here. This cache can be
/// deleted at any time with no loss.
public final class LibraryDatabase: Sendable {

    public let writer: DatabaseWriter

    /// The on-disk location. Caches would be the semantically correct directory,
    /// but macOS may purge it mid-session, and a library re-sync is expensive
    /// enough that Application Support is the better trade.
    public static func defaultURL() throws -> URL {
        let base = try FileManager.default.url(
            for: .applicationSupportDirectory,
            in: .userDomainMask,
            appropriateFor: nil,
            create: true
        ).appendingPathComponent("Lumiere", isDirectory: true)

        // 0700, and the same argument `TokenStore` already makes one directory
        // over: what is in here is not a secret in the cryptographic sense and is
        // nobody else's business either. `library.db` holds every path in the
        // library, the whole watch history, and the ids of the libraries marked
        // private — a feature whose entire purpose is that certain things do not
        // turn up in front of other people. `Downloads` holds the media itself.
        // World-readable undercut all of it for any other account on this Mac.
        //
        // The directory mode is what does the work: a 0700 directory cannot be
        // walked into whatever the modes of the files inside, which is just as
        // well, since SQLite makes its own -wal and -shm on its own terms.
        try FileManager.default.createDirectory(
            at: base, withIntermediateDirectories: true,
            attributes: [.posixPermissions: 0o700]
        )
        // Installs made before this line existed were created 0755 and would
        // otherwise stay that way for ever.
        try? FileManager.default.setAttributes(
            [.posixPermissions: 0o700], ofItemAtPath: base.path
        )
        return base.appendingPathComponent("library.db")
    }

    public init(url: URL) throws {
        var config = Configuration()
        // WAL plus a pool lets the UI read while a sync writes, which is the whole
        // point of caching locally.
        config.prepareDatabase { db in
            try db.execute(sql: "PRAGMA journal_mode = WAL")
            try db.execute(sql: "PRAGMA synchronous = NORMAL")
        }
        config.maximumReaderCount = 4
        // regression: "database is locked" failed a feed apply and four library
        // syncs on 2026-11-23, when a second process (the app being replaced
        // during an install) held the file. Wait for the lock instead of
        // failing at once; a sync that waits a second beats one that fails.
        config.busyMode = .timeout(5)

        writer = try DatabasePool(path: url.path, configuration: config)
        try Self.migrator.migrate(writer)
    }

    /// In-memory instance for tests.
    public init(inMemory: Bool) throws {
        precondition(inMemory)
        writer = try DatabaseQueue()
        try Self.migrator.migrate(writer)
    }

    // The schema itself lives in LibraryDatabase+Migrations.swift.

    // MARK: - Maintenance

    /// Every table, since each holds something of the account: hidden collections go by
    /// name, item ids are used again by another server, and progress still waiting would
    /// be sent as the next account's. A test fails for a table missing here.
    static let accountTables = [
        "item", "userData", "library", "syncState", "itemDetail", "itemVersion",
        "hiddenShelfItem", "hiddenCollection", "trackPreference", "subtitleOffset", "introSkip",
        "collectionShelfLabel", "collectionRank", "download",
        "playbackOutbox", "writeOutbox", "fact", "factVersion", "standing",
    ]

    /// Drops every cached row. Used on sign-out and when switching servers —
    /// stale items from another account must never leak into a new session.
    public func reset() async throws {
        try await writer.write { db in
            for table in Self.accountTables { try db.execute(sql: "DELETE FROM \(table)") }
        }
    }

}
