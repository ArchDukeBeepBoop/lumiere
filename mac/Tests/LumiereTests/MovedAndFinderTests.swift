import Foundation
import GRDB
import LumiereKit
import TestKit

@MainActor
func registerMovedAndFinderTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func record(_ id: String, _ type: String, _ path: String?, in parent: String? = nil, server: String = "s1") -> ItemRecord {
        var r = ItemRecord(id: id, serverId: server, type: type, name: id, sortName: id, searchKey: id,
                           isFolder: type == "Folder" || type == "Season" || type == "Series", syncedAt: Date())
        r.path = path
        r.parentId = parent
        r.libraryId = "view"
        return r
    }
    func library(_ rows: [ItemRecord]) async throws -> LibraryRepository {
        let session = JellyfinSession(
            serverURL: URL(string: "http://demo.local")!, serverName: "Test", serverId: "s1",
            userId: "u1", userName: "test", deviceId: "d1")
        let database = try LibraryDatabase(inMemory: true)
        try await database.writer.write { db in for row in rows { try row.save(db) } }
        return LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
    }
    // As the server files them: the library's own folder has a row, and its id is not the library's.
    let rows = [
        record("own", "Folder", "/V", in: "elsewhere"),
        record("a", "Folder", "/V/Été [1]", in: "own"),
        record("b", "Folder", "/V/B", in: "own"),
        record("inner", "Folder", "/V/Été [1]/Inner", in: "a"),
        record("clip", "Video", "/V/Été [1]/clip.mkv", in: "a"),
        record("deep", "Video", "/V/Été [1]/Inner/deep.mkv", in: "inner"),
        record("near", "Video", "/V/Été [1]0.mkv", in: "own"),
    ]
    func ids(_ entries: [LibraryEntry]) -> [String] { entries.map(\.id).sorted() }

    await t.suite("What was moved shows at once") { t in
        // regression: a moved file stayed in its old folder until the next news from the server, a
        // minute and a half later, so "Move To" looked as if it did nothing (2026-12-30).
        await t.test("regression: a moved file is in its new folder and gone from the old one, and Undo puts it back") {
            let repository = try await library(rows)
            let there = MovedItems.Move(From: "/V/Été [1]/clip.mkv", To: "/V/B/clip.mkv")
            let parents = try await repository.noteMoved([there], into: "b")
            t.expectEqual(ids(try await repository.folderChildren(parentId: "a")), ["inner"])
            t.expectEqual(ids(try await repository.folderChildren(parentId: "b")), ["clip"])
            t.expectEqual(try await repository.entry(id: "clip")?.item.parentId, "b")
            try await repository.noteMoved([.init(From: there.To, To: there.From)], into: nil, parents: parents)
            t.expectEqual(ids(try await repository.folderChildren(parentId: "a")), ["clip", "inner"])
            t.expectEqual(try await repository.entry(id: "clip")?.item.parentId, "a")
        }
        await t.test("a folder takes everything below it, and not a neighbour whose name begins the same") {
            let repository = try await library(rows)
            try await repository.noteMoved([.init(From: "/V/Été [1]", To: "/V/B/Été [1]")], into: "b")
            t.expectEqual(try await repository.entry(id: "deep")?.item.path, "/V/B/Été [1]/Inner/deep.mkv")
            t.expectEqual(try await repository.entry(id: "deep")?.item.parentId, "inner")
            t.expectEqual(try await repository.entry(id: "near")?.item.path, "/V/Été [1]0.mkv")
        }
        // regression: the library's own folder was a tile inside itself, and what the server filed
        // under it was only in there.
        await t.test("regression: the top of a library is what is in its folder, not the folder") {
            let repository = try await library(rows)
            t.expectEqual(ids(try await repository.libraryRootChildren(libraryId: "view")), ["a", "b", "near"])
            try await repository.noteMoved([.init(From: "/V/Été [1]/clip.mkv", To: "/V/clip.mkv")], into: "own")
            t.expectEqual(ids(try await repository.libraryRootChildren(libraryId: "view")), ["a", "b", "clip", "near"])
        }
        t.test("a library with two folders keeps both, and an ordinary folder is not taken for its own") {
            t.expect(LibraryTop.ownFolder(among: [record("x", "Folder", "/V"), record("y", "Folder", "/W")]) == nil)
            t.expect(LibraryTop.ownFolder(among: [record("x", "Folder", "/V/A"), record("y", "Video", "/V/Ab.mkv")]) == nil)
            t.expect(LibraryTop.ownFolder(among: []) == nil)
        }
        t.test("regression: the move sheet opens where there is somewhere to go, and a whole row is the button") {
            let sheet = source("Sources/Lumiere/Library/Folder/FolderMoveSheet.swift")
            t.expect(sheet.contains("trail.removeLast()"))
            t.expect(sheet.contains(".contentShape(Rectangle())"))
            t.expect(sheet.contains("here?.id ?? libraryId"), "the top of the library is a place to move to")
            let move = source("Sources/Lumiere/Library/FolderBrowserView+Move.swift")
            let told = move.range(of: "noteMoved(moves, into: done.Into)"), scan = move.range(of: "if done.Settled != true { try? await client.refreshServerLibrary() }")
            t.expect(told != nil && scan != nil && told!.lowerBound < scan!.lowerBound, "the page waits for the scan again")
        }
    }

    await t.suite("Show in Folder View") { t in
        await t.test("leads through the folders on screen to the title, from the library's top") {
            let repository = try await library(rows)
            func way(_ id: String) async throws -> FolderJump? {
                guard let item = try await repository.entry(id: id)?.item else { return nil }
                return try await repository.folderJump(to: item)
            }
            let deep = try await way("deep"), near = try await way("near"), inner = try await way("inner")
            t.expectEqual(deep?.steps.map(\.id), ["a", "inner"])
            t.expectEqual(deep?.itemId, "deep")
            t.expectEqual(deep?.folderId, "inner")
            t.expectEqual(near?.steps.count, 0)
            t.expectEqual(near?.folderId, "view")
            t.expectEqual(inner?.steps.map(\.id), ["a"])
        }
        await t.test("goes through a folder without a row, and says when there is no way") {
            let film = record("film", "Movie", "/V/B/Lantern (2001)/film.mkv", in: "b")
            var lost = record("lost", "Movie", "/W/lost.mkv")
            lost.libraryId = nil
            let repository = try await library(rows + [film])
            let way = try await repository.folderJump(to: film)
            t.expectEqual(way?.steps.map(\.id), ["b", "/V/B/Lantern (2001)"])
            t.expectEqual(way?.itemId, "film")
            t.expect(try await repository.folderJump(to: lost) == nil)
        }
        t.test("on every home card, the banner and the franchise banner; an episode has its show's page too") {
            let actions = source("Sources/Lumiere/Design/EntryActions.swift")
            t.expect(actions.contains("showInFolder: extras.showsFolder ? app.showInFolderView(entry.item) : nil"))
            t.expect(actions.contains("\"Show in Series Page\""))
            t.expect(source("Sources/Lumiere/Home/HeroSpotlight.swift").contains("MetadataContextMenu(actions: metadata(entry))"))
            for file in ["ClassicHomeView+Rows", "HeroHomeView+Rows"] {
                t.expect(source("Sources/Lumiere/Home/\(file).swift").contains("reasons: model.spotlightReasons,"), file)
            }
            t.expect(source("Sources/Lumiere/Home/ContinueFranchiseBanner.swift").contains("WhereItIsCommands("))
        }
        t.test("only for a library in this room, and ended by any other way into a section") {
            let jumping = source("Sources/Lumiere/Library/Folder/FolderJumping.swift")
            t.expect(jumping.contains("visibleLibraries.contains(where:"))
            t.expect(jumping.contains("if app.pendingRoute != nil { app.folderJump = nil }"))
        }
    }

    await t.suite("Show in Finder") { t in
        t.test("offered for what is on this Mac, never for another computer's paths or for what has no file") {
            let film = record("f", "Movie", "/V/f.mkv")
            t.expect(FinderPlace.offers(film, serverIsHere: true))
            t.expect(!FinderPlace.offers(film, serverIsHere: false))
            t.expect(FinderPlace.offers(record("l", "Video", "/V/l.mkv", server: LocalLibrary.serverId), serverIsHere: false))
            t.expect(FinderPlace.offers(record("s", "Season", nil), serverIsHere: true))
            t.expect(!FinderPlace.offers(record("c", "BoxSet", nil), serverIsHere: true))
        }
        await t.test("a season without a folder is where its first episode is") {
            var first = record("e1", "Episode", "/V/Show/e1.mkv")
            first.seasonId = "s"
            let repository = try await library([record("s", "Season", nil), first])
            t.expectEqual(try await repository.placeOnDisk(record("s", "Season", nil)), "/V/Show")
            t.expectEqual(try await repository.placeOnDisk(record("empty", "Season", nil)), nil)
            t.expectEqual(try await repository.placeOnDisk(first), "/V/Show/e1.mkv")
        }
        t.test("a disk that is away is named; a file that is gone is said to be gone") {
            t.expect(FinderPlace.trouble(["/Volumes/Shelf/a.mkv"], exists: { _ in false }).contains("Shelf"))
            t.expect(FinderPlace.trouble(["/Volumes/Shelf/a.mkv"], exists: { $0 == "/Volumes/Shelf" }).contains("any more"))
        }
        t.test("it is in the shared menu, the folder view's selection and every menu written by hand for a title") {
            t.expect(source("Sources/Lumiere/Design/FolderCommands.swift").contains("Button(\"Show in Finder\""))
            t.expect(source("Sources/Lumiere/Design/EntryActions.swift").contains("showInFinder: app.showInFinder([entry.item])"))
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView.swift").contains("onShowInFinder: app?.showInFinder("))
            let own = source("Sources/Lumiere/Detail/DetailView+Actions.swift")
            t.expectEqual(own.components(separatedBy: "actions.showInFinder = app.showInFinder(").count, 3)
            for file in ["Detail/DetailView+Sections", "Detail/SeasonEpisodeList+Paging", "Detail/DetailFooter",
                         "History/HistoryView", "Library/ServerBrowserView+Pages"] {
                t.expect(source("Sources/Lumiere/\(file).swift").contains("ShowInFinderCommand("), file)
            }
        }
        t.test("the disk is looked at off the main thread") {
            t.expect(source("Sources/Lumiere/AppModel+Finder.swift").contains("await DiskQueue.read {"))
        }
    }
}
