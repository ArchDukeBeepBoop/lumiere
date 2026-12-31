import Foundation
import GRDB
import LumiereKit
import TestKit

/// Whose an opened file is, and what may say its name. See `PrivateFiles`.
@MainActor
func registerPrivateFilesTests(_ t: TestRunner) async {
    let disk = FileManager.default.temporaryDirectory.appendingPathComponent("lumiere-private-\(UUID().uuidString)")
    defer { try? FileManager.default.removeItem(at: disk) }
    let room = disk.appendingPathComponent("Room/Show"), open = disk.appendingPathComponent("Open/Show")
    for folder in [room, open] {
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        for name in ["01.mkv", "02.mkv"] { FileManager.default.createFile(atPath: folder.appendingPathComponent(name).path, contents: Data()) }
    }

    struct Setup { let database: LibraryDatabase; let repository: LibraryRepository }
    func row(_ id: String, _ type: String, library: String?, path: String? = nil, series: String? = nil, name: String? = nil) throws -> ItemRecord {
        var json: [String: Any] = ["Id": id, "Name": name ?? "Name \(id)", "Type": type, "IsFolder": false]
        json["Path"] = path
        json["SeriesId"] = series
        var record = ItemRecord(from: try JellyfinClient.decoder.decode(JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json)),
                                serverId: "s1", syncedAt: Date())
        record.libraryId = library
        return record
    }
    /// A show whose two seasons the server took for one.
    func merged(_ id: String, library: String) throws -> [ItemRecord] {
        var episodes: [ItemRecord] = []
        for (index, file) in ["First Arc (2009)/Show - 1x01 - One", "First Arc (2009)/Show - 1x02 - Two",
                              "Second Arc (2012)/Show - 1x01 - Three", "Second Arc (2012)/Show - 1x02 - Four"].enumerated() {
            var episode = try row("\(id)\(index)", "Episode", library: library, path: "/m/\(id)/\(file).mkv", series: id)
            episode.parentIndexNumber = 1
            episode.indexNumber = index % 2 + 1
            episodes.append(episode)
        }
        return episodes
    }
    /// A regular library and a private one, each with one episode the server knows: 01, not 02.
    func setUp(_ more: [ItemRecord] = []) async throws -> Setup {
        let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x", serverId: "s1",
                                      userId: "u", userName: "u", deviceId: "d")
        let database = try LibraryDatabase(inMemory: true)
        let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
        let rows = [try row("open1", "Episode", library: "main", path: open.appendingPathComponent("01.mkv").path),
                    try row("room1", "Episode", library: "private", path: room.appendingPathComponent("01.mkv").path)] + more
        try await database.writer.write { db in for row in rows { try row.save(db) } }
        await repository.setScope(privateIds: ["private"], roomIds: [])
        return Setup(database: database, repository: repository)
    }
    func libraries(_ s: Setup) async throws -> [String] {
        try await s.database.writer.read { try String.fetchAll($0, sql: "SELECT DISTINCT libraryId FROM item WHERE serverId = 'local'") }
    }
    let opened: [JellyfinItem.ItemType] = [.video, .movie, .episode, .folder]

    await t.suite("A private file opened from Finder") { t in
        // regression: one opened with the room closed wrote its folder as ordinary rows. 438 of
        // the private libraries' files were in History, Random and On This Computer (2026-12-27).
        await t.test("regression: its folder is the room's, though the server has not read the file yet") {
            let s = try await setUp()
            _ = try await s.repository.openLocal([room.appendingPathComponent("02.mkv")])
            t.expectEqual(try await libraries(s), [LocalLibrary.privateOpenedLibraryId])
            let shown = try await s.repository.entries(types: opened, limit: 50).map(\.id)
            t.expectEqual(shown, ["open1"])
            let places = try await s.repository.withoutPrivateFiles(["01.mkv", "02.mkv"].map {
                BrowseItem(url: room.appendingPathComponent($0), name: $0, isFolder: false) })
            t.expect(places.isEmpty, "On This Computer listed it as recent")
        }
        await t.test("an ordinary file's folder stays ordinary") {
            let s = try await setUp()
            _ = try await s.repository.openLocal([open.appendingPathComponent("02.mkv")])
            t.expectEqual(try await libraries(s), [LocalLibrary.openedLibraryId])
            t.expectEqual(try await s.repository.entries(types: opened, limit: 50).count, 4)
        }
        await t.test("the opened files follow the list of private libraries, both ways") {
            let s = try await setUp()
            _ = try await s.repository.openLocal([room.appendingPathComponent("02.mkv"), open.appendingPathComponent("02.mkv")])
            await s.repository.setScope(privateIds: [], roomIds: [])
            t.expectEqual(try await s.repository.sortOpenedFiles(), 3)
            t.expectEqual(try await libraries(s), [LocalLibrary.openedLibraryId])
            await s.repository.setScope(privateIds: ["private"], roomIds: [])
            t.expectEqual(try await s.repository.sortOpenedFiles(), 3)
            t.expectEqual(try await s.repository.sortOpenedFiles(), 0)
            // The room open or closed is the same answer.
            await s.repository.setScope(privateIds: [], roomIds: ["private"])
            t.expectEqual(try await s.repository.sortOpenedFiles(), 0)
        }
        await t.test("regression: rows already opened are no proof that a file is an ordinary one") {
            let s = try await setUp()
            var old = try row("local:old", "Video", library: LocalLibrary.openedLibraryId, path: room.appendingPathComponent("02.mkv").path)
            old.serverId = LocalLibrary.serverId
            try await s.database.writer.write { [old] in try old.save($0) }
            t.expect(!(await s.repository.mayName(file: room.appendingPathComponent("02.mkv"))))
            t.expectEqual(try await s.repository.privateNames(in: disk), ["Room"])
        }
        // regression: a Mac that had lost the list named every library's files until the server answered.
        await t.test("regression: until it is known what is private, no library's file is named") {
            let s = try await setUp()
            try await s.database.writer.write { db in
                for id in ["main", "private"] {
                    try db.execute(sql: "INSERT INTO library (id, serverId, name, sortIndex, itemCount) VALUES (?, 's1', ?, 0, 0)", arguments: [id, id])
                }
            }
            await s.repository.setScope(privateIds: [], roomIds: [], isKnown: false)
            t.expect(!(await s.repository.mayName(file: room.appendingPathComponent("02.mkv"))))
            t.expect(await s.repository.mayName(file: URL(fileURLWithPath: "/Users/x/home.mp4")))
            t.expectEqual(try await s.repository.privateNames(in: disk), ["Room", "Open"])
            _ = try await s.repository.openLocal([room, open].map { $0.appendingPathComponent("02.mkv") })
            t.expectEqual(try await libraries(s), [LocalLibrary.privateOpenedLibraryId])
            await s.repository.setScope(privateIds: ["private"], roomIds: [])
            t.expectEqual(try await s.repository.sortOpenedFiles(), 3, "the ordinary folder comes back once it is known")
        }
        await t.test("Recent Items and Control Center ask, and no answer names nothing") {
            let s = try await setUp()
            for name in ["01.mkv", "02.mkv", "03 not here yet.mkv"] {
                t.expect(!(await s.repository.mayName(file: room.appendingPathComponent(name))), name)
                t.expect(await s.repository.mayName(file: open.appendingPathComponent(name)), name)
            }
            t.expect(await s.repository.mayName(file: URL(fileURLWithPath: "/Users/x/home.mp4")))
            t.expect(await s.repository.isPrivateTitle("room1"))
            t.expect(!(await s.repository.isPrivateTitle("open1")))
            t.expect(await s.repository.isPrivateTitle("never heard of"), "unknown was named")
            await s.repository.setScope(privateIds: [], roomIds: [])
            t.expect(!(await s.repository.isPrivateTitle("never heard of")), "with nothing private there is nothing to hide")
        }
    }

    await t.suite("Lists that skipped the room's rule") { t in
        // An episode cached outside a sync has no library of its own; its show has.
        await t.test("regression: a row with no library is judged by its show, and none is lost") {
            let s = try await setUp([
                try row("show", "Series", library: "private"), try row("other", "Series", library: "main"),
                try row("e1", "Episode", library: nil, series: "show"), try row("e2", "Episode", library: nil, series: "other"),
                try row("song", "Movie", library: nil)])
            let shown = Set(try await s.repository.entries(types: [.series, .episode, .movie], limit: 50).map(\.id))
            t.expectEqual(shown, ["open1", "other", "e2", "song"])
        }
        await t.test("regression: hidden titles and collections are listed in their own room") {
            let s = try await setUp([try row("box1", "BoxSet", library: "main"), try row("box2", "BoxSet", library: "private")])
            try await s.database.writer.write { db in
                for id in ["open1", "room1"] { try db.execute(sql: "INSERT INTO hiddenShelfItem (itemId, hiddenAt) VALUES (?, ?)", arguments: [id, Date()]) }
            }
            for id in ["box1", "box2", "gone"] { try await s.repository.hideCollection(id: id, name: "Set \(id)") }
            t.expectEqual(try await s.repository.hiddenShelfEntries().map(\.id), ["open1"])
            let outside = try await s.repository.hiddenCollections()
            t.expectEqual(outside.named.map(\.id), ["box1"])
            t.expectEqual(outside.elsewhere, 2)
            await s.repository.setScope(privateIds: [], roomIds: ["private"])
            t.expectEqual(try await s.repository.hiddenShelfEntries().map(\.id), ["room1"])
            t.expectEqual(try await s.repository.hiddenCollections().named.map(\.id), ["box2"])
            // Show All is for what was listed.
            try await s.repository.unhideCollections(ids: ["box2"])
            await s.repository.setScope(privateIds: [], roomIds: [])
            t.expectEqual(Set(try await s.repository.hiddenCollections().named.map(\.id)), ["box1", "gone"])
        }
        await t.test("regression: the search for merged shows names only this room's") {
            let s = try await setUp(try merged("mainShow", library: "main") + merged("roomShow", library: "private"))
            t.expectEqual(try await s.repository.mergedSeries().map(\.id), ["mainShow"])
        }
    }
}
