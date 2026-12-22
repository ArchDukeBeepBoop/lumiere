import Foundation
import GRDB
import LumiereKit
import TestKit

/// Files deleted from the Mac leave On This Computer (2026-12-21).
@MainActor
func registerLocalPruneTests(_ t: TestRunner) async {
    func setUp() async throws -> (LibraryRepository, LibraryDatabase) {
        let session = JellyfinSession(
            serverURL: URL(string: "http://demo.local")!, serverName: "Test", serverId: "s1",
            userId: "u1", userName: "test", deviceId: "d1")
        let database = try LibraryDatabase(inMemory: true)
        let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
        func item(_ id: String, path: String, server: String) throws -> ItemRecord {
            let json: [String: Any] = ["Id": id, "Name": id, "Type": "Video", "Path": path, "IsFolder": false]
            var record = ItemRecord(from: try JellyfinClient.decoder.decode(JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json)),
                                    serverId: server, syncedAt: Date())
            record.libraryId = LocalLibrary.openedLibraryId
            return record
        }
        let rows = [
            try item("kept", path: "/Volumes/Here/a.mkv", server: LocalLibrary.serverId),
            try item("deleted", path: "/Volumes/Here/b.mkv", server: LocalLibrary.serverId),
            try item("unplugged", path: "/Volumes/Away/c.mkv", server: LocalLibrary.serverId),
            try item("home", path: "/Users/x/gone.mp4", server: LocalLibrary.serverId),
            try item("server", path: "/Volumes/Here/served.mkv", server: "s1"),
        ]
        try await database.writer.write { db in for row in rows { try row.save(db) } }
        return (repository, database)
    }
    await t.suite("On This Computer forgets deleted files") { t in
        // regression: 676 of 1,341 opened files had been deleted from the Mac
        // and still showed on the page and in its folders (2026-12-21).
        await t.test("regression: a deleted file goes; an unplugged drive's files stay") {
            let (repository, database) = try await setUp()
            let present: Set<String> = ["/Volumes/Here", "/Volumes/Here/a.mkv"]
            let gone = try await repository.pruneMissingLocalFiles(exists: { present.contains($0) })
            t.expectEqual(gone, 2)
            let ids = try await database.writer.read { db in try String.fetchAll(db, sql: "SELECT id FROM item ORDER BY id") }
            t.expectEqual(ids, ["kept", "server", "unplugged"])
        }
        t.test("a path on a drive that is not there is never called gone") {
            t.expect(!LocalPresence.isGone("/Volumes/Away/c.mkv", exists: { _ in false }))
            t.expect(LocalPresence.isGone("/Users/x/gone.mp4", exists: { _ in false }))
            t.expect(!LocalPresence.isGone("", exists: { _ in false }))
        }
    }
}
