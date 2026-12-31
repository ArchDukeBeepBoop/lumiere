import CoreGraphics
import Foundation
import LumiereKit
import TestKit

/// The folder view of 30 December: folders that show what is in them, rows that fill the page, orders, shorter names.
@MainActor
func registerFolderWallTests(_ t: TestRunner) async {
    func source(_ path: String) -> String {
        let root = URL(fileURLWithPath: #filePath, isDirectory: false).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        return (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    let day = 86_400.0, now = Date(timeIntervalSince1970: 1_798_632_000) // 30 December 2026, noon in Greenwich
    func entry(_ path: String, folder: Bool = false, minutes: Double = 10, age: Double = 0, picture: Bool = true, played: Bool = false) -> LibraryEntry {
        var item = ItemRecord(id: path, serverId: "s", type: folder ? "Folder" : "Video", name: (path as NSString).lastPathComponent,
                              sortName: path, searchKey: path, isFolder: folder, syncedAt: now)
        (item.path, item.libraryId) = (path, "lib")
        if !folder {
            item.runTimeTicks = Int64(minutes * 600_000_000)
            item.setDateCreated(now.addingTimeInterval(-age * day))
            if picture { item.primaryTag = "p" }
        }
        var seen: UserDataRecord?
        if played { seen = UserDataRecord(itemId: path, from: nil, updatedAt: now); seen?.played = true }
        return LibraryEntry(item: item, userData: seen)
    }

    func read(_ folders: [LibraryEntry], _ files: [LibraryEntry]) -> [String: FolderContents] {
        FolderContents.read(folders, files: files.map {
            .init(id: $0.id, path: $0.item.path ?? "", seconds: $0.item.runtimeSeconds ?? 0, added: $0.item.dateCreated,
                  isPlayed: $0.isPlayed, hasPicture: $0.item.primaryTag != nil)
        })
    }

    t.suite("What a folder holds") { t in
        let folders = [entry("/m/Trips", folder: true), entry("/m/Trip", folder: true), entry("/m/Empty", folder: true)]
        let files = [entry("/m/Trips/Coast/a.mkv", age: 9, played: true), entry("/m/Trips/Coast/b.mkv", age: 2), entry("/m/Trips/Lakes/c.mkv", age: 5),
                     entry("/m/Trips/d.mkv", minutes: 45, age: 30, picture: false), entry("/m/Trip/e.mkv"), entry("/m/f.mkv")]
        let held = read(folders, files)
        t.test("everything below it at any depth, and nothing of a folder with a longer name") {
            t.expectEqual(held["/m/Trips"]?.videos, 4)
            t.expectEqual(held["/m/Trips"]?.folders, 2)
            t.expectEqual(held["/m/Trips"]?.watched, 1)
            t.expectEqual(held["/m/Trips"]?.newest, now.addingTimeInterval(-2 * day))
            t.expectEqual(held["/m/Trips"]?.summary, "2 folders, 4 videos, 1 h 15 min")
            t.expectEqual(held["/m/Trip"]?.summary, "1 video, 10 min")
            t.expect(held["/m/Empty"] == nil)
        }
        t.test("only videos with a picture are shown, and a long folder is shown from end to end") {
            t.expectEqual(held["/m/Trips"]?.chosen, ["/m/Trips/Coast/a.mkv", "/m/Trips/Coast/b.mkv", "/m/Trips/Lakes/c.mkv"])
            let long = read([entry("/m/L", folder: true)], (1...20).map { entry("/m/L/\($0).mkv") })
            t.expectEqual(long["/m/L"]?.chosen, [1, 5, 9, 13, 17].map { "/m/L/\($0).mkv" })
        }
        t.test("an open folder adds up its files and the folders in it") {
            let page = FolderContents(folders: Array(folders.prefix(2)), files: [files[5]], inside: held)
            t.expectEqual(page.summary, "2 folders, 6 videos, 1 h 35 min")
            t.expectEqual(FolderContents.length(0), nil)
            t.expectEqual(FolderContents.length(36_000), "10 h")
            t.expectEqual(FolderContents.length(7_200), "2 h")
        }
    }

    await t.suite("What a folder holds, read from the library") { t in
        await t.test("another library’s files are never counted, and all of a folder can be read") {
            let database = try LibraryDatabase(inMemory: true)
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:1")!, serverName: "x", serverId: "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let folder = entry("/m/A", folder: true)
            var other = entry("/m/A/other.mkv")
            other.item.libraryId = "second"
            let items = [folder, entry("/m/A/one.mkv"), entry("/m/A/In/two.mkv"), entry("/m/AB/three.mkv"), other].map(\.item)
            try await database.writer.write { db in for item in items { try item.insert(db) } }
            t.expectEqual(try await repository.folderContents(libraryId: "lib", of: [folder])["/m/A"]?.videos, 2)
            t.expectEqual(try await repository.folderContents(libraryId: "lib", of: [folder])["/m/A"]?.prints.map(\.id), ["/m/A/In/two.mkv", "/m/A/one.mkv"])
            t.expectEqual(try await repository.filesBelow(libraryId: "lib", folderId: "/m/A").count, 2)
        }
    }

    t.suite("What the file names share") { t in
        func short(_ names: [String]) -> [String] { let shared = SharedName(names); return names.map(shared.short) }
        t.test("what every name begins and ends with is said once") {
            let names = ["Harbour Walks - 01 - Pier [1080p]", "Harbour Walks - 02 - Tide [1080p]", "Harbour Walks - 13 - Fog [1080p]"]
            t.expectEqual(short(names), ["01 - Pier", "02 - Tide", "13 - Fog"])
            t.expectEqual(SharedName(names).words, "Harbour Walks … [1080p]")
        }
        t.test("a word is never cut in two, and a number keeps the word before it") {
            t.expectEqual(short(["Marble Hall Garden", "Marble Hall Gate"]), ["Garden", "Gate"])
            t.expectEqual(short(["Long Orchard Part 1", "Long Orchard Part 2"]), ["Part 1", "Part 2"])
            t.expectEqual(short(["Long Orchard Part 11", "Long Orchard Part 12"]), ["Part 11", "Part 12"])
        }
        t.test("nothing is cut where it would leave a name empty, or save next to nothing") {
            for names in [["Night Ferry", "Night Ferry 2"], ["The Bay", "The Bend"], ["Only one name here"], ["Owl", "Heron"], []] {
                t.expectEqual(short(names), names)
            }
        }
    }

    t.suite("The order of a folder library") { t in
        let folders = [entry("/m/Old", folder: true), entry("/m/New", folder: true)]
        let files = [entry("/m/b.mkv", minutes: 5, age: 3, played: true), entry("/m/a.mkv", minutes: 50, age: 400)]
        let held = read(folders, [entry("/m/Old/x.mkv", age: 60, played: true), entry("/m/New/y.mkv", age: 1)])
        func ids(_ order: FolderArrangement) -> [String] { order.sorted(files + folders, contents: held, name: \.item.name).map(\.item.name) }
        t.test("folders first in every order, and a folder is as new as the newest video in it") {
            t.expectEqual(ids(.name), ["New", "Old", "a.mkv", "b.mkv"])
            t.expectEqual(ids(.newest), ["New", "Old", "b.mkv", "a.mkv"])
            t.expectEqual(ids(.longest).suffix(2), ["a.mkv", "b.mkv"])
            t.expectEqual(ids(.unwatched), ["New", "Old", "a.mkv", "b.mkv"])
        }
        t.test("by date, under headings; otherwise without") {
            var calendar = Calendar(identifier: .gregorian)
            calendar.timeZone = TimeZone(identifier: "UTC")!
            let sorted = FolderArrangement.newest.sorted(files + folders, contents: held, name: \.item.name)
            let parts = FolderArrangement.newest.sections(sorted, contents: held, now: now, calendar: calendar)
            t.expectEqual(parts.map(\.title), ["This week", "October 2026", "2025"])
            t.expectEqual(parts.first?.folders.map(\.item.name), ["New"])
            t.expectEqual(parts.first?.files.map(\.item.name), ["b.mkv"])
            t.expectEqual(FolderArrangement.name.sections(sorted, contents: held).map(\.title), [nil])
        }
        t.test("each library keeps its own, and an unknown word is no choice") {
            let stored = PerLibrary.setting(FolderArrangement.newest, for: "b", in: "a=name")
            t.expectEqual(stored, "a=name,b=newest")
            t.expectEqual(PerLibrary.value(for: "b", in: stored), FolderArrangement.newest)
            t.expectEqual(PerLibrary.value(for: "a", in: "a=sideways"), FolderArrangement?.none)
            for key in [FolderArrangement.storageKey, FolderCover.storageKey] { t.expect(RoomPreferences.keys.contains(key), key) }
        }
    }

    t.suite("Rows that fill the page") { t in
        let video = WallRows.Tile(aspect: 16.0 / 9)
        func widths(_ rows: [WallRows.Row], _ tiles: [WallRows.Tile], gap: CGFloat) -> [CGFloat] {
            rows.map { row in tiles[row.tiles].reduce(0) { $0 + $1.width(row.height) } + gap * CGFloat(row.tiles.count - 1) }
        }
        t.test("every tile once, in order, never wider than the page, and full rows but for the last") {
            let tiles = (0..<60).map { WallRows.Tile(aspect: [1.78, 2.67, 3.56][$0 * 7 % 3], fixed: 16) }
            for page: CGFloat in [700, 1196, 1700, 2400] {
                let rows = WallRows.rows(tiles, height: 118, gap: 16, available: page)
                t.expectEqual(rows.flatMap { Array($0.tiles) }, Array(0..<60))
                let all = widths(rows, tiles, gap: 16)
                t.expect(all.allSatisfy { $0 <= page + 0.5 }, "\(page): \(all)")
                t.expect(all.dropLast().allSatisfy { $0 > page * 0.93 }, "\(page): \(all)")
            }
        }
        t.test("no video is left alone at the end where two rows of two would do") {
            let four = WallRows.rows(Array(repeating: video, count: 4), height: 222, gap: 16, available: 1164)
            t.expectEqual(four.map(\.tiles.count), [2, 2])
        }
        t.test("one video is not blown up, and a page without room draws nothing rather than fail") {
            t.expectEqual(WallRows.rows([video], height: 200, gap: 16, available: 1200).first?.height, 200 * WallRows.most)
            t.expectEqual(WallRows.rows([video], height: 200, gap: 16, available: 0), [])
            t.expectEqual(WallRows.rows([video, video], height: 200, gap: 16, available: 90).count, 2)
        }
    }

    t.suite("The folder view") { t in
        t.test("a folder shows what is in it before it is on the page, and a failed read leaves what was known") {
            let place = source("Sources/Lumiere/Library/FolderBrowserView+Place.swift")
            let read = place.range(of: "await readContents(of: fresh)"), shown = place.range(of: "entries = fresh }")
            t.expect(read != nil && shown != nil && read!.lowerBound < shown!.lowerBound)
            t.expect(place.contains("let read = try? await repository.folderContents(libraryId: libraryId, of: folders) else { return }"))
        }
        t.test("regression: what folders hold is read outside the one actor, a few columns at a time") {
            // Whole rows, sorted by name inside the actor, took 7.6 s in the largest library.
            let read = source("Sources/LumiereKit/Folders/FolderContents.swift")
            t.expect(read.contains("nonisolated func folderContents("))
            t.expect(!read.contains("LibraryEntry.fetchAll(db, ItemRecord\n"))
        }
        t.test("regression: the order is worked out once, not at every redraw") {
            let order = Remembered<[Int], Int>()
            var worked = 0
            for key in [[1], [1], [1], [2], [2], [1]] { t.expectEqual(order.value(for: key) { worked += 1; return key[0] }, key[0]) }
            t.expectEqual(worked, 3)
            let view = source("Sources/Lumiere/Library/FolderBrowserView.swift"), wall = source("Sources/Lumiere/Library/FolderBrowserView+Wall.swift")
            for work in ["arrangement.sorted(", "AlphabetIndex.firstIds("] { t.expectEqual(view.components(separatedBy: work).count, 2, work) }
            for kept in ["kept.order.value(", "kept.found.value(", "kept.rail.value("] { t.expect(view.contains(kept), kept) }
            t.expect(wall.contains("return kept.sections.value("))
            t.expect(!wall.contains("arrangement.sorted("))
        }
        t.test("a still plays only where nothing is being selected; private ones are held back like any cover") {
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+Cells.swift").contains("onPlay: selection.isActive ? nil : { play($0) }"))
            t.expect(source("Sources/Lumiere/Library/Folder/FolderPlate.swift").contains(".coverHeldBack(libraryId: entry.item.libraryId, isHovering: isPointed)"))
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+List.swift").contains(".coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHovering)"))
        }
        t.test("the whole file name is one hover away where part of it is left out") {
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+Cells.swift").contains(".help(fileTitle(entry))"))
        }
    }
}
