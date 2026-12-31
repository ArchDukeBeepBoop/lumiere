import Foundation
import TestKit
import LumiereKit

/// What is made in the private room stays there, and the server hears what is private.
@MainActor
func registerRoomMakesTests(_ t: TestRunner) async {
    @Sendable func client(_ server: ScriptedServer) -> JellyfinClient {
        JellyfinClient(session: JellyfinSession(
            serverURL: server.url, serverName: "x", serverId: "s", userId: "u", userName: "u", deviceId: "d"
        ), token: "t")
    }

    await t.suite("Made in the private room") { t in
        /// Makes a collection against a server that files it under `library`, and says where it was kept.
        func kept(inRoom: Bool, serverSays library: String?) async throws -> (library: String?, asked: String) {
            let database = try LibraryDatabase(inMemory: true)
            try await database.writer.write { db in
                for (id, kind) in [("box", "boxsets"), ("secret", "movies"), ("films", "movies")] {
                    try db.execute(sql: "INSERT INTO library (id, serverId, name, collectionType) VALUES (?, 's', ?, ?)",
                                   arguments: [id, id, kind])
                }
            }
            let place = library.map { #","TopParentId":"\#($0)""# } ?? ""
            let server = ScriptedServer { request in
                request.hasPrefix("POST") ? .init(body: #"{"Id":"made"}"#)
                    : .init(body: #"{"Id":"made","Name":"Set","Type":"BoxSet"\#(place)}"#)
            }
            let repository = LibraryRepository(database: database, client: client(server))
            await repository.setScope(privateIds: inRoom ? [] : ["secret"], roomIds: inRoom ? ["secret"] : [])
            _ = try await repository.createCollection(name: "Set", itemIds: [])
            let row = try await database.writer.read { try ItemRecord.fetchOne($0, key: "made") }
            return (row?.libraryId, server.requests.first ?? "")
        }
        // regression: its name was on the regular Collections page until the next sync.
        await t.test("regression: a collection made in the room is the room's from the first moment") {
            let known = try await kept(inRoom: true, serverSays: "secret")
            t.expectEqual(known.library, "secret")
            t.expect(known.asked.contains("Room=private"), "an empty one has no members to tell the server by")
            t.expectEqual(try await kept(inRoom: true, serverSays: nil).library, "secret")
            t.expectEqual(try await kept(inRoom: true, serverSays: "a folder nobody knows").library, "secret")
        }
        await t.test("one made outside is under Collections, and asks for no room") {
            let made = try await kept(inRoom: false, serverSays: nil)
            t.expectEqual(made.library, "box")
            t.expect(!made.asked.contains("Room="))
            t.expectEqual(try await kept(inRoom: false, serverSays: "a folder nobody knows").library, "box")
            t.expectEqual(try await kept(inRoom: false, serverSays: "secret").library, "secret", "the server knew better")
        }
        await t.test("a playlist made in the room says so too") {
            for inRoom in [true, false] {
                let server = ScriptedServer { _ in .init(body: #"{"Id":"made"}"#) }
                let repository = LibraryRepository(database: try LibraryDatabase(inMemory: true), client: client(server))
                await repository.setScope(privateIds: [], roomIds: inRoom ? ["secret"] : [])
                try await repository.createPlaylist(name: "Evening")
                t.expectEqual(server.requests.first?.contains("Room=private"), inRoom)
            }
        }
    }

    await t.suite("The server hears what is private") { t in
        // regression: it was told once. A library made private while the server was away stayed
        // on the phone and the TV until the next launch here.
        await t.test("regression: it is told again until it has it, and each thing only once after that") {
            let counted = Counter()
            let server = ScriptedServer { request in
                guard request.contains("/Lumiere/Private") else { return .init(status: "204 No Content") }
                return .init(status: counted.next() < 3 ? "503 Service Unavailable" : "204 No Content")
            }
            await client(server).keepTelling(privateLibraries: ["b", "a"], lookupSkipped: [], widget: false) { _ in 0.01 }
            func times(_ path: String) -> Int { server.requests.filter { $0.hasPrefix("POST \(path) ") }.count }
            t.expectEqual(times("/Lumiere/Private"), 3)
            t.expectEqual(times("/Lumiere/Metadata/Skip"), 1)
            t.expectEqual(times("/Lumiere/Widget/Enabled"), 1)
        }
        await t.test("a server without the route is asked once, and a choice nobody made is not sent") {
            let server = ScriptedServer { _ in .init(status: "404 Not Found") }
            await client(server).keepTelling(privateLibraries: ["a"], lookupSkipped: [], widget: nil) { _ in 0.01 }
            t.expectEqual(server.requests.count, 2)
        }
        await t.test("a newer list ends the older one's tries") {
            let server = ScriptedServer { _ in .init(status: "503 Service Unavailable") }
            let c = client(server)
            let old = Task { await c.keepTelling(privateLibraries: ["a"], lookupSkipped: [], widget: nil) { _ in 60 } }
            try await Task.sleep(for: .milliseconds(200))
            old.cancel()
            let started = Date()
            await old.value
            t.expect(Date().timeIntervalSince(started) < 5, "it slept on")
        }
    }
}

private final class Counter: @unchecked Sendable {
    private let lock = NSLock()
    private var count = 0
    func next() -> Int { lock.withLock { count += 1; return count } }
}
