import Foundation
import TestKit
import LumiereKit
import GRDB
import Synchronization

private func repository(_ url: URL = URL(string: "http://127.0.0.1:1")!) throws
    -> (LibraryRepository, LibraryDatabase, JellyfinClient) {
    let database = try LibraryDatabase(inMemory: true)
    let session = JellyfinSession(serverURL: url, serverName: "T", serverId: "s", userId: "u", userName: "u", deviceId: "d")
    let client = JellyfinClient(session: session, token: "t")
    return (LibraryRepository(database: database, client: client), database, client)
}

private func seed(_ database: LibraryDatabase, _ id: String, library: String?, parent: String? = nil, extra: String? = nil) async throws {
    try await database.writer.write { db in
        try db.execute(sql: """
            INSERT INTO item (id, serverId, type, name, sortName, searchKey, isFolder, syncedAt, libraryId, parentId, extraType)
            VALUES (?, 's', 'Movie', ?, ?, ?, 0, ?, ?, ?, ?)
            """, arguments: [id, id, id, id, Date(), library, parent, extra])
        var state = UserDataRecord(itemId: id, from: nil, updatedAt: Date())
        state.playbackPositionTicks = 6_000_000_000
        try state.save(db)
    }
}

/// Signing out leaves nothing behind, and signing in shows nothing before it is known
/// what is private.
@MainActor
func registerAccountEndTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent()
        .deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    /// The body of one function, so a match elsewhere in the file does not count.
    func body(_ path: String, _ function: String) -> String {
        let lines = source(path).components(separatedBy: "\n")
        guard let start = lines.firstIndex(where: { $0.contains("func \(function)(") }) else { return "" }
        let indent = lines[start].prefix { $0 == " " }
        let end = lines[start...].firstIndex { $0 == indent + "}" } ?? lines.endIndex - 1
        return lines[start...end].filter { !$0.trimmingCharacters(in: .whitespaces).hasPrefix("//") }.joined(separator: "\n")
    }

    await t.suite("Signing out and in") { t in

        await t.test("regression: signing out empties every table") {
            let (_, database, _) = try repository()
            let tables = try await database.writer.write { db -> [String] in
                let tables = try String.fetchAll(db, sql: """
                    SELECT name FROM sqlite_master WHERE type = 'table'
                    AND name NOT LIKE 'grdb%' AND name NOT LIKE 'sqlite%' ORDER BY name != 'item'
                    """)
                for table in tables {
                    // One row of anything the columns will take.
                    let columns = try db.columns(in: table).filter { $0.isNotNull || $0.primaryKeyIndex > 0 }
                    let values = columns.map { column in
                        column.type.uppercased().contains("INT") || column.type.uppercased().contains("BOOL") ? "1" : "'x'"
                    }
                    try db.execute(sql: "INSERT INTO \(table) (\(columns.map(\.name).joined(separator: ","))) "
                        + "VALUES (\(values.joined(separator: ",")))")
                }
                return tables
            }
            t.expect(tables.count > 15, "found \(tables.count) tables")
            try await database.reset()
            for table in tables {
                let left = try await database.writer.read { try Int.fetchOne($0, sql: "SELECT COUNT(*) FROM \(table)") }
                t.expectEqual(left, 0, "\(table) kept a row for the next account")
            }
        }

        t.test("regression: signing out leaves the room, stops the music and forgets how far it had read") {
            let out = body("Sources/Lumiere/AppModel+Session.swift", "signOut")
            for step in ["closeFilm()", "closeMusic()", "await leaveRoom()", "forgetSyncPlaces()", "endAll()",
                         "sync?.value", "reset()", "clearAll()"] {
                t.expect(out.contains(step), step)
            }
            t.expect(body("Sources/Lumiere/AppModel+Session.swift", "attach").contains("await Ending.task?.value"))
            t.expect(body("Sources/Lumiere/AppModel+ChangeFeed.swift", "forgetSyncPlaces").contains("feedTokenKey"))
        }

        t.test("regression: a fresh sign-in does all that a relaunch does") {
            t.expect(body("Sources/Lumiere/AppModel.swift", "start").contains("openLibrary()"))
            t.expect(body("Sources/Lumiere/AppModel+Opening.swift", "signedIn").contains("openLibrary()"))
            let open = body("Sources/Lumiere/AppModel+Opening.swift", "openLibrary")
            for step in ["applyPrivacy()", "flushPlaybackOutbox()", "watchRoomIdle()", "catchUpAtLaunch()",
                         "restoreMusicQueue()", "startLibraryChangeListener()"] {
                t.expect(open.contains(step), step)
            }
            t.expect(body("Sources/Lumiere/AppModel+Room.swift", "watchRoomIdle").contains("guard !RoomIdle.isWatched"),
                     "signing in twice must not watch twice")
        }

        await t.test("regression: until it is known what is private, nothing is shown") {
            let (repository, database, _) = try repository()
            try await seed(database, "film", library: "movies")
            await repository.setScope(privateIds: [], roomIds: [], isKnown: false)
            t.expectEqual(try await repository.entries(types: [.movie], limit: 10).count, 0)
            t.expectEqual(try await repository.resumeEntries(limit: 5).count, 0)
            let film = try await repository.entry(id: "film")!
            t.expectEqual(await repository.visible([film]).count, 0)
            t.expect(await repository.isPrivateTitle("film"))
            await repository.setScope(privateIds: [], roomIds: [])
            t.expectEqual(try await repository.entries(types: [.movie], limit: 10).count, 1)
        }

        await t.test("regression: no answer about private libraries is told from none") {
            let (_, _, gone) = try repository()
            t.expectNil(await gone.privateLibraries())
            let refusing = RefusingServer(status: "500 Internal Server Error", body: "")
            t.expectNil(await (try repository(refusing.url)).2.privateLibraries())
            let plain = RefusingServer(status: "404 Not Found", body: "")
            t.expectEqual(await (try repository(plain.url)).2.privateLibraries(), [])
            let adopt = body("Sources/Lumiere/AppModel+Privacy.swift", "adoptPrivateList")
            t.expect(adopt.contains("waitForPrivateList()"), "it is asked again")
        }

        await t.test("regression: a private film's extra is hidden with the film") {
            let server = RefusingServer(status: "200 OK", body: #"[{"Id":"old","Name":"old","Type":"Video"},{"Id":"new","Name":"new","Type":"Video"}]"#)
            let (repository, database, _) = try repository(server.url)
            try await seed(database, "film", library: "room")
            try await seed(database, "old", library: "room", parent: "film", extra: "Trailer")
            _ = try await repository.extras(itemId: "film")
            t.expectEqual(try await repository.entry(id: "old")?.item.libraryId, "room", "the library it had is kept")
            try await database.writer.write { db in
                try db.execute(sql: "INSERT OR REPLACE INTO userData (itemId, played, playbackPositionTicks, playCount, isFavorite, updatedAt) VALUES ('new', 0, 6000000000, 0, 0, ?)", arguments: [Date()])
            }
            await repository.setScope(privateIds: ["room"], roomIds: [])
            t.expectEqual(try await repository.resumeEntries(limit: 9).map(\.id), [])
            let extra = try await repository.entry(id: "new")!
            t.expectEqual(await repository.visible([extra]).count, 0)
            await repository.setScope(privateIds: [], roomIds: ["room"])
            t.expectEqual(await repository.visible([extra]).count, 1, "and shown with it")
        }

        await t.test("regression: a removed download stays gone, and its file does not stay behind") {
            let rowIsGone = DispatchSemaphore(value: 0)
            let server = ScriptedServer { request in
                Thread.sleep(forTimeInterval: 0.4)
                // Held until its row is gone: on a busy Mac the file was in before it.
                if request.contains("third") { _ = rowIsGone.wait(timeout: .now() + 20) }
                return .init(body: "bytes")
            }
            let (_, database, client) = try repository(server.url)
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-downloads-\(UUID().uuidString)")
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            defer { try? FileManager.default.removeItem(at: folder) }
            let moved = Moved()
            let downloads = try DownloadManager(database: database, client: client, directory: folder) { file in
                moved.add(file.lastPathComponent)
                try? FileManager.default.removeItem(at: file)
            }
            try await downloads.enqueue(itemId: "first")
            try await downloads.enqueue(itemId: "second")
            try await Task.sleep(for: .milliseconds(150))
            try await downloads.cancel(itemId: "first")
            for _ in 0..<60 where await downloads.active?.itemId != "second" { try await Task.sleep(for: .milliseconds(20)) }
            try await Task.sleep(for: .milliseconds(100))
            t.expectEqual(await downloads.active?.itemId, "second", "the next one keeps its progress")
            for _ in 0..<60 where try await downloads.record(for: "second")?.state != .complete {
                try await Task.sleep(for: .milliseconds(100))
            }
            t.expectEqual(try await downloads.record(for: "second")?.state, .complete)
            t.expectNil(try await downloads.record(for: "first"))

            // The row goes while its file comes in, and the worker is not told.
            try await downloads.enqueue(itemId: "third")
            for _ in 0..<60 where try await downloads.record(for: "third")?.state != .downloading {
                try await Task.sleep(for: .milliseconds(20))
            }
            try await database.writer.write { db in try db.execute(sql: "DELETE FROM download WHERE itemId = 'third'") }
            rowIsGone.signal()
            for _ in 0..<60 where await downloads.active != nil { try await Task.sleep(for: .milliseconds(50)) }
            t.expectNil(try await downloads.record(for: "third"))
            t.expectEqual(moved.names, ["third.media"])
            t.expectEqual(try FileManager.default.contentsOfDirectory(atPath: folder.path), ["second.media"])

            // regression: a copy of Lumiere with a library of its own threw away every download in the folder it shares.
            try Data().write(to: folder.appendingPathComponent("second.resume"))
            try Data().write(to: folder.appendingPathComponent("another.media"))
            await downloads.endAll()
            t.expectEqual(moved.names, ["third.media", "second.media"])
            t.expectEqual(try FileManager.default.contentsOfDirectory(atPath: folder.path), ["another.media"])
        }

        await t.test("a device is listed with what it runs, and an update only where the server says one waits") {
            let list = """
            {"Devices":[{"Id":"1","Device":"TV","Client":"Lumiere Android","LastSeen":"2026-12-31T00:00:00Z","Current":false,\
            "Version":"1.7.0","Built":"2026-12-29T19:37:00Z","Update":"waiting"},\
            {"Id":"2","Device":"Old","Client":"Lumiere Android","LastSeen":"2026-12-31T00:00:00Z","Current":false,"Built":"2026-12-23T11:30:00Z"},\
            {"Id":"3","Device":"Older server","Client":"Lumiere Android","LastSeen":"2026-12-31T00:00:00Z","Current":false}]}
            """
            let server = ScriptedServer { _ in .init(body: list) }
            let (_, _, client) = try repository(server.url)
            let devices = try await client.signedInDevices()
            let said = devices.map { $0.runs(timeZone: .gmt) ?? "nothing" }
            t.expect(said.first?.hasPrefix("Lumiere 1.7.0, built ") == true && said.first?.contains("2026") == true, "\(said)")
            t.expect(said[1].hasPrefix("Built ") && said[2] == "nothing", "\(said)")
            t.expectEqual(devices.map(\.update), [.waiting, nil, nil], "not known is not an update, nor up to date")
            t.expectEqual(server.requests.count, 1)
        }

        await t.test("regression: a library whose first read was cut short is known") {
            let (repository, database, _) = try repository()
            try await database.writer.write { db in
                try db.execute(sql: "INSERT INTO syncState (key, value, updatedAt) VALUES ('library.full.whole', ?, ?)",
                               arguments: [ISO8601DateFormatter().string(from: Date()), Date()])
            }
            t.expectEqual(try await repository.unreadLibraries(among: ["whole", "half"]), ["half"])
            t.expect(body("Sources/Lumiere/AppModel+ChangeFeed.swift", "catchUpAtLaunch").contains("unreadLibraries("))
            t.expect(body("Sources/Lumiere/AppModel+Drift.swift", "checkDrift").contains("unread.contains("))
        }
    }
}

private final class Moved: Sendable {
    private let held = Mutex<[String]>([])
    var names: [String] { held.withLock { $0 } }
    func add(_ name: String) { held.withLock { $0.append(name) } }
}
