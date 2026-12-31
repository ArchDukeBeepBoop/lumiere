import Foundation
import GRDB
import TestKit
import LumiereKit

/// The cache is written where it differs, and nowhere else.
///
/// On 2026-12-27 one full pass over an unchanged library wrote 2.1 GB, and
/// rebuilt Home and every open page nine times over.
@MainActor
func registerQuietWriteTests(_ t: TestRunner) async {
    /// The page every request for items is answered with.
    final class Shelf: @unchecked Sendable {
        private let lock = NSLock()
        private var held: [String]
        init(_ items: [String]) { held = items }
        var items: [String] {
            get { lock.withLock { held } }
            set { lock.withLock { held = newValue } }
        }
    }

    func film(_ id: String, name: String? = nil, played: Bool = false, position: Int = 0) -> String {
        // Seven decimals, as .NET and this server's older rows write them: finer
        // than the cache keeps, and still the same moment.
        """
        {"Id":"\(id)","Name":"\(name ?? id)","Type":"Movie","DateCreated":"2024-05-01T10:11:12.1234567Z",
         "MediaSources":[{"Id":"\(id)-a","Path":"/m/\(id)/a.mkv"},{"Id":"\(id)-b","Path":"/m/\(id)/b.mkv"}],
         "UserData":{"Played":\(played),"PlaybackPositionTicks":\(position),"PlayCount":0,"IsFavorite":false}}
        """
    }
    func show(_ id: String) -> String {
        #"{"Id":"\#(id)","Name":"\#(id)","Type":"Series","DateCreated":"2020-01-01T00:00:00Z","UserData":{"UnplayedItemCount":1}}"#
    }
    func episode(_ id: String, of show: String, added: String) -> String {
        """
        {"Id":"\(id)","Name":"\(id)","Type":"Episode","SeriesId":"\(show)","SeriesName":"\(show)",
         "ParentIndexNumber":1,"IndexNumber":1,"DateCreated":"\(added)","PremiereDate":"2019-04-05T00:00:00Z",
         "UserData":{"Played":false}}
        """
    }

    func fixture(_ shelf: Shelf) throws -> (LibraryRepository, LibraryDatabase, ScriptedServer) {
        let server = ScriptedServer { _ in
            let items = shelf.items
            return .init(body: #"{"Items":[\#(items.joined(separator: ","))],"TotalRecordCount":\#(items.count)}"#)
        }
        let database = try LibraryDatabase(inMemory: true)
        let session = JellyfinSession(serverURL: server.url, serverName: "x", serverId: "s",
                                      userId: "u", userName: "u", deviceId: "d")
        return (LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t")), database, server)
    }
    /// Rows written so far, whichever table.
    func written(_ database: LibraryDatabase) async throws -> Int {
        try await database.writer.write { $0.totalChangesCount }
    }
    func column(_ name: String, _ database: LibraryDatabase) async throws -> [String: String] {
        try await database.writer.read { db in
            let rows = try Row.fetchAll(db, sql: "SELECT id, \(name) AS v FROM item")
            return Dictionary(uniqueKeysWithValues: rows.map { ($0["id"] as String, ($0["v"] as String?) ?? "") })
        }
    }

    await t.suite("Only what changed is written") { t in
        await t.test("regression: a second full read of an unchanged library writes nothing") {
            let shelf = Shelf([film("a", position: 50), film("b", played: true), show("show"),
                               episode("e1", of: "show", added: "2024-06-01T00:00:00Z")])
            let (repository, database, server) = try fixture(shelf)
            let first = try await repository.syncLibrary(id: "films", mode: .full)
            t.expect(first.wroteSomething, "the first pass fills the cache")
            let before = try await written(database)
            let second = try await repository.syncLibrary(id: "films", mode: .full)
            t.expect(!second.wroteSomething, "nothing differs, so no page need be told")
            // The library's own record of the pass is two or three rows.
            let after = try await written(database)
            t.expect(after - before <= 4, "\(after - before) rows written for nothing")
            t.expectEqual(second.seen, 4, "every title was still read")
            withExtendedLifetime(server) {}
        }

        await t.test("one renamed title is one row written, and pages are told") {
            let shelf = Shelf([film("a"), film("b"), film("c")])
            let (repository, database, server) = try fixture(shelf)
            _ = try await repository.syncLibrary(id: "films", mode: .full)
            let before = try await written(database)
            shelf.items = [film("a"), film("b", name: "New Name"), film("c")]
            let report = try await repository.syncLibrary(id: "films", mode: .full)
            t.expect(report.wroteSomething)
            t.expectEqual(try await column("name", database)["b"], "New Name")
            let after = try await written(database)
            t.expect(after - before <= 5, "\(after - before) rows for one rename")
            withExtendedLifetime(server) {}
        }

        await t.test("an episode watched on another device arrives with a full read") {
            let shelf = Shelf([film("a"), film("b")])
            let (repository, _, server) = try fixture(shelf)
            _ = try await repository.syncLibrary(id: "films", mode: .full)
            shelf.items = [film("a", played: true), film("b")]
            let report = try await repository.syncLibrary(id: "films", mode: .full)
            t.expect(report.wroteSomething)
            t.expectEqual(try await repository.entry(id: "a")?.userData?.played, true)
            withExtendedLifetime(server) {}
        }

        await t.test("a file that left a title takes its row with it") {
            let shelf = Shelf([film("a")])
            let (repository, database, server) = try fixture(shelf)
            _ = try await repository.syncLibrary(id: "films", mode: .full)
            func versions() async throws -> Int {
                try await database.writer.read { try Int.fetchOne($0, sql: "SELECT count(*) FROM itemVersion") ?? 0 }
            }
            t.expectEqual(try await versions(), 2)
            shelf.items = [#"{"Id":"a","Name":"a","Type":"Movie","DateCreated":"2024-05-01T10:11:12.1234567Z"}"#]
            _ = try await repository.syncLibrary(id: "films", mode: .full)
            t.expectEqual(try await versions(), 0)
            withExtendedLifetime(server) {}
        }

        await t.test("regression: Next Up answered with the same episodes writes nothing") {
            let shelf = Shelf([episode("e1", of: "show", added: "2024-06-01T00:00:00Z")])
            let (repository, database, server) = try fixture(shelf)
            _ = try await repository.syncLibrary(id: "tv", mode: .full)
            let before = try await written(database)
            for _ in 0..<3 { _ = try await repository.nextUpEntries() }
            t.expectEqual(try await written(database) - before, 0)
            withExtendedLifetime(server) {}
        }

        // `pruneUnreachableRows` clears a row no library holds an hour after it
        // was last asked for, so asking has to count.
        await t.test("a row no library holds is dated each time it is asked for") {
            let shelf = Shelf([film("loose")])
            let (repository, database, server) = try fixture(shelf)
            _ = try await repository.nextUpEntries()
            try await database.writer.write { try $0.execute(sql: "UPDATE item SET syncedAt = '2020-01-01 00:00:00.000'") }
            _ = try await repository.nextUpEntries()
            t.expectEqual(await repository.pruneUnreachableRows(cachedBefore: Date().addingTimeInterval(-3600)), 0)
            withExtendedLifetime(server) {}
        }

        await t.test("a position this Mac has not sent yet outlives the server's older one") {
            let shelf = Shelf([film("a")])
            let (repository, _, server) = try fixture(shelf)
            _ = try await repository.nextUpEntries()
            try await repository.applyLocalProgress(itemId: "a", positionSeconds: 600)
            try await repository.enqueuePlayback(itemId: "a", positionSeconds: 600, played: false, mediaSourceId: nil)
            _ = try await repository.nextUpEntries()
            t.expectEqual(try await repository.entry(id: "a")?.userData?.resumeSeconds, 600)
            withExtendedLifetime(server) {}
        }

        // regression: the feed wrote a show's own row and put its date back to
        // the day its folder was found, so a show with a new episode sank in Latest.
        await t.test("regression: a new episode from the feed brings its show to the top of Latest") {
            let shelf = Shelf([show("show"), episode("e1", of: "show", added: "2024-06-01T00:00:00Z")])
            let (repository, database, server) = try fixture(shelf)
            _ = try await repository.syncLibrary(id: "tv", mode: .full)
            t.expect(try await column("contentDate", database)["show"]?.hasPrefix("2024-06-01") == true)
            shelf.items = [show("show"), episode("e2", of: "show", added: "2026-12-20T00:00:00Z")]
                .map { $0.replacingOccurrences(of: #""Type":"#, with: #""TopParentId":"tv","Type":"#) }
            _ = try await repository.applyChanges(changed: ["show", "e2"], removed: [], libraryIds: ["tv"])
            t.expectEqual(try await column("contentDate", database)["show"]?.prefix(10).description, "2026-12-20")
            _ = try await repository.applyChanges(changed: [], removed: ["e2"], libraryIds: ["tv"])
            t.expectEqual(try await column("contentDate", database)["show"]?.prefix(10).description, "2024-06-01")
            withExtendedLifetime(server) {}
        }
    }

    await t.suite("Filter facts") { t in
        // regression: the tag went back without its quotes, the server never
        // recognised it, and 60,000 rows were written again every half hour.
        await t.test("regression: a version already held is not sent again") {
            let server = ScriptedServer { request in
                request.contains(#"If-None-Match: "v1""#)
                    ? .init(status: "304 Not Modified")
                    : .init(headers: ["ETag": #""v1""#], body: #"{"tags":["School"],"items":{"a":{"t":[0],"tr":5}}}"#)
            }
            let database = try LibraryDatabase(inMemory: true)
            let session = JellyfinSession(serverURL: server.url, serverName: "x", serverId: "s",
                                          userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            t.expect(try await repository.refreshFacts())
            t.expect(!(try await repository.refreshFacts()), "the same version came twice")
        }

        t.test("a tag that could not go in a header is not sent") {
            t.expectNil(JellyfinClient.headerSafeTag("\"a\"\r\nX-Other: 1"))
            t.expectNil(JellyfinClient.headerSafeTag(""))
            t.expectEqual(JellyfinClient.headerSafeTag(#""7f64e06546f53b03""#), #""7f64e06546f53b03""#)
        }

        await t.test("a new version writes the rows that differ") {
            let database = try LibraryDatabase(inMemory: true)
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x", serverId: "s",
                                          userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            func facts(_ trending: Int) throws -> TitleFacts {
                let items = (0..<200).map { #""i\#($0)":{"t":[0,1],"f":"TV","tr":\#($0 == 7 ? trending : 3)}"# }
                return try JSONDecoder().decode(TitleFacts.self, from: Data(
                    #"{"tags":["School","Space"],"items":{\#(items.joined(separator: ","))}}"#.utf8))
            }
            try await repository.saveFacts(facts(3), tag: "one")
            let before = try await written(database)
            try await repository.saveFacts(facts(900), tag: "two")
            let after = try await written(database)
            t.expect(after - before <= 6, "\(after - before) rows written for one changed figure")
            let held = try await database.writer.read { db in
                try String.fetchOne(db, sql: """
                    SELECT (SELECT count(*) FROM fact) || ' ' || (SELECT trending FROM standing WHERE itemId = 'i7')
                        || ' ' || (SELECT tag FROM factVersion)
                    """)
            }
            t.expectEqual(held, "600 900 two")
        }
    }
}
