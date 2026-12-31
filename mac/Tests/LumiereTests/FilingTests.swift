import Foundation
import GRDB
import LumiereKit
import TestKit

/// Filing videos one after another: the menu, the stand-ins that stood in the way, and Finder.
@MainActor
func registerFilingTests(_ t: TestRunner) async {
    let top = URL(fileURLWithPath: #filePath, isDirectory: false)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: top.appendingPathComponent(path, isDirectory: false), encoding: .utf8)) ?? ""
    }
    func record(_ id: String, _ type: String, _ path: String, in parent: String? = nil, library: String = "view", server: String = "s1") -> ItemRecord {
        var r = ItemRecord(id: id, serverId: server, type: type, name: id, sortName: id, searchKey: id, isFolder: type == "Folder", syncedAt: Date())
        (r.path, r.parentId, r.libraryId) = (path, parent, library)
        return r
    }
    /// The second row a file gets when it is opened from Finder or On This Computer.
    func standIn(_ path: String, _ type: String = "Video", in parent: String? = nil) -> ItemRecord {
        record(LocalLibrary.id(for: path), type, path, in: parent.map { LocalLibrary.id(for: $0) }, library: LocalLibrary.openedLibraryId, server: LocalLibrary.serverId)
    }
    func library(_ rows: [ItemRecord]) async throws -> LibraryRepository {
        let session = JellyfinSession(serverURL: URL(string: "http://demo.local")!, serverName: "Test", serverId: "s1",
                                      userId: "u1", userName: "test", deviceId: "d1")
        let database = try LibraryDatabase(inMemory: true)
        try await database.writer.write { db in for row in rows { try row.save(db) } }
        return LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
    }
    // The stand-ins first, as they come when a file is opened before the server has read it.
    let rows = [
        standIn("/V/A", "Folder"), standIn("/V/A/clip.mkv", in: "/V/A"), standIn("/V/A/left.mkv", in: "/V/A"),
        record("own", "Folder", "/V"), record("a", "Folder", "/V/A", in: "own"), record("b", "Folder", "/V/B", in: "own"),
        record("clip", "Video", "/V/A/clip.mkv", in: "a"), record("other", "Video", "/V/A/other.mkv", in: "a"),
    ]
    func ids(_ entries: [LibraryEntry]) -> [String] { entries.map(\.id).sorted() }

    await t.suite("Moved files and stand-ins") { t in
        // regression: "Move To" and Delete were refused for every video opened from On This Computer
        // before, and one that had been moved stayed in its old folder for good (2026-12-30).
        await t.test("regression: a folder lists the library's own rows, never a file opened from Finder") {
            let repository = try await library(rows)
            t.expectEqual(ids(try await repository.folderChildren(parentId: "a")), ["clip", "other"])
            t.expectEqual(ids(try await repository.folderChildren(parentId: "/V/A")), ["clip", "other"])
            t.expectEqual(ids(try await repository.libraryRootChildren(libraryId: "view")), ["a", "b"])
            t.expectEqual(ids(try await repository.filesBelow(libraryId: "view", folderId: "a", matching: "mkv")), ["clip", "other"])
        }
        await t.test("a folder added from this Mac still lists its own files") {
            let repository = try await library(rows)
            t.expectEqual(try await repository.folderChildren(parentId: LocalLibrary.id(for: "/V/A")).filter { LocalLibrary.isLocal(itemId: $0.id) }.count, 2)
        }
        t.test("a stand-in is never offered to the server") {
            t.expect(!FolderMove.canMove(standIn("/V/A/clip.mkv")))
            t.expect(FolderMove.canMove(record("clip", "Video", "/V/A/clip.mkv")))
        }
        await t.test("moves told without a folder's id each go under the folder they are in") {
            let repository = try await library(rows + [record("c", "Folder", "/V/C", in: "own")])
            try await repository.noteMoved([.init(From: "/V/A/clip.mkv", To: "/V/B/clip.mkv"), .init(From: "/V/A/other.mkv", To: "/V/C/other.mkv")], into: nil)
            t.expectEqual(try await repository.entry(id: "clip")?.item.parentId, "b")
            t.expectEqual(try await repository.entry(id: "other")?.item.parentId, "c")
            t.expectEqual(try await repository.folderChildren(parentId: "a").count, 0)
            // Its id is made from its path, so it stays what it was: a file opened once, there.
            t.expectEqual(try await repository.entry(id: LocalLibrary.id(for: "/V/A/clip.mkv"))?.item.path, "/V/A/clip.mkv")
        }
    }

    await t.suite("Moved in Finder") { t in
        t.test("one gone and one there of the same name is a move; anything less sure is left to the scan") {
            let there: Set = ["/V", "/V/A", "/V/B", "/V/C", "/V/B/clip.mkv", "/V/B/two.mkv", "/V/C/two.mkv", "/V/B/new name.mkv", "/V/B/.DS_Store"]
            func pairs(_ paths: String...) -> [String] { MovedItems.pairs(paths) { there.contains($0) }.map { $0.From + " > " + $0.To } }
            t.expectEqual(pairs("/V/A/clip.mkv", "/V/B/clip.mkv", "/V/A/clip.mkv"), ["/V/A/clip.mkv > /V/B/clip.mkv"])
            t.expectEqual(pairs("/V/A/two.mkv", "/V/B/two.mkv", "/V/C/two.mkv"), [])
            t.expectEqual(pairs("/V/A/old name.mkv", "/V/B/new name.mkv"), [])
            t.expectEqual(pairs("/V/A/.DS_Store", "/V/B/.DS_Store"), [])
            t.expectEqual(pairs("/V/B/clip.mkv"), [])
            // The disk went, not the file.
            t.expectEqual(pairs("/W/A/clip.mkv", "/V/B/clip.mkv"), [])
        }
        await t.test("macOS tells of a real move, on its own queue") {
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent("filing-\(UUID().uuidString)", isDirectory: true)
            for name in ["A", "B"] {
                try FileManager.default.createDirectory(at: folder.appendingPathComponent(name, isDirectory: true), withIntermediateDirectories: true)
            }
            defer { try? FileManager.default.removeItem(at: folder) }
            let from = folder.appendingPathComponent("A/clip.mkv", isDirectory: false), to = folder.appendingPathComponent("B/clip.mkv", isDirectory: false)
            try Data([1]).write(to: from)
            let (heard, told) = AsyncStream.makeStream(of: [String].self)
            let events = FolderEvents()
            events.watch([folder.path]) { told.yield($0) }
            t.expectEqual(events.roots, [folder.path])
            try FileManager.default.moveItem(at: from, to: to)
            let limit = Task { try? await Task.sleep(for: .seconds(8)); told.finish() }
            var paths: [String] = [], moves: [MovedItems.Move] = []
            for await more in heard {
                paths += more
                moves = MovedItems.pairs(paths) { FileManager.default.fileExists(atPath: $0) }
                if !moves.isEmpty { break }
            }
            limit.cancel()
            events.stop()
            t.expectEqual(moves.count, 1)
            t.expect(moves.first?.To.hasSuffix("/B/clip.mkv") == true && moves.first?.From.hasSuffix("/A/clip.mkv") == true)
            t.expectEqual(events.roots, [])
        }
        t.test("listened to while signed in on this Mac, asked of the server before it is believed, off the main thread") {
            let app = source("Sources/Lumiere/AppModel+FinderMoves.swift"), feed = source("Sources/Lumiere/AppModel+ChangeFeed.swift")
            t.expect(feed.contains("await watchLibraryFolders()"))
            t.expect(feed.contains("stopWatchingLibraryFolders()"))
            t.expect(app.contains("host == \"127.0.0.1\""))
            t.expect(app.contains("await DiskQueue.read { MovedItems.pairs(paths)"))
            t.expect(app.contains("client.followMoves(moves).Moves"))
        }
    }

    t.suite("Move To in one click") { t in
        let clip = record("clip", "Video", "/V/A/clip.mkv")
        @MainActor func folder(_ name: String) -> ItemRecord { record(name, "Folder", "/V/" + name) }
        t.test("the last folders used, then those nearby, none twice and none it cannot go into") {
            let choices = FolderChoices(recent: [folder("C"), folder("A")], near: [folder("A"), folder("B"), folder("C")], moving: [clip])
            t.expectEqual(choices.recent.map(\.id), ["C"])
            t.expectEqual(choices.near.map(\.id), ["B"])
            t.expect(FolderChoices(recent: [], near: [folder("A")], moving: [clip]).isEmpty)
            var many: [ItemRecord] = []
            for n in 0..<90 { many.append(folder("F\(n)")) }
            t.expectEqual(FolderChoices(recent: [], near: many, moving: [clip]).near.count, FolderChoices.mostNear)
        }
        t.test("remembered for each library, newest first, forgotten when it fails, and nothing left on leaving a room") {
            var recent = RecentFolders()
            for name in ["A", "B", "A"] { recent.used(folder(name), in: "one") }
            t.expectEqual(recent.folders(in: "one").map(\.id), ["A", "B"])
            t.expectEqual(recent.folders(in: "two").count, 0)
            recent.forget("A", in: "one")
            t.expectEqual(recent.folders(in: "one").map(\.id), ["B"])
            recent.clear()
            t.expectEqual(recent.folders(in: "one").count, 0)
            let shared = (try? FileManager.default.subpathsOfDirectory(atPath: top.appendingPathComponent("Sources", isDirectory: true).path))?
                .first { $0.hasSuffix("RoomShared.swift") } ?? ""
            t.expect(source("Sources/" + shared).contains("QuickMove.recent.clear()"))
        }
        t.test("in the right-click menu and for a selection, worked out only when a menu is built") {
            t.expect(source("Sources/Lumiere/Design/FolderCommands.swift").contains("QuickMoveMenu("))
            t.expect(source("Sources/Lumiere/Design/BatchSelection.swift").contains("QuickMoveMenu("))
            t.expect(source("Sources/Lumiere/Library/Folder/QuickMove.swift").contains("let choices: @MainActor () -> FolderChoices"))
        }
    }
}
