import Foundation
import LumiereKit
import TestKit

@MainActor
func registerFolderMoveTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func record(_ id: String, _ type: String, path: String?, folder: Bool = false) -> ItemRecord {
        var r = ItemRecord(id: id, serverId: "s", type: type, name: id, sortName: id,
                           searchKey: id, isFolder: folder, syncedAt: Date())
        r.path = path
        return r
    }
    let d = UserDefaults.standard
    func clean() {
        RoomPreferences.recoverAtLaunch()
        for key in ["savedSearches", "recentSearches", "roomPreferences.library", "roomPreferences.room",
                    "roomPreferencesActive"] { d.removeObject(forKey: key) }
    }

    t.suite("Saved searches are each room's own") { t in
        // regression: a room never given saved searches of its own was handed the
        // library's — one saved outside showed inside the private room (2026-12-16).
        t.test("regression: the room starts with none of the library's") {
            clean()
            SavedSearches.save(term: "outside", itemIds: ["1"], d)
            RoomPreferences.enter()
            t.expect(SavedSearches.all(d).isEmpty, "the library's searches came into the room")
            SavedSearches.save(term: "inside", itemIds: ["2"], d)
            RoomPreferences.leave()
            t.expectEqual(SavedSearches.all(d).map(\.term), ["outside"])
            RoomPreferences.enter()
            t.expectEqual(SavedSearches.all(d).map(\.term), ["inside"])
            clean()
        }
        t.test("regression: a room saved before searches followed it starts empty, both ways") {
            clean()
            // The room as the 2026-12-15 build left it: no searches of its own.
            d.set(["roomPreferences.listed": ["homeLayout"]], forKey: "roomPreferences.room")
            SavedSearches.save(term: "outside", itemIds: ["1"], d)
            d.set(["recent outside"], forKey: "recentSearches")
            RoomPreferences.enter()
            t.expect(SavedSearches.all(d).isEmpty)
            t.expect(d.stringArray(forKey: "recentSearches") == nil)
            clean()
        }
        t.test("regression: a copy carried in by the old build is not kept as the room's") {
            clean()
            SavedSearches.save(term: "outside", itemIds: ["1"], d)
            let copy = d.data(forKey: SavedSearches.key)!
            // Inside, as the old build left it: the library's copy in place.
            d.set(["savedSearches": copy, "roomPreferences.listed": RoomPreferences.keys], forKey: "roomPreferences.library")
            d.set(true, forKey: "roomPreferencesActive")
            RoomPreferences.leave()
            t.expect((d.dictionary(forKey: "roomPreferences.room") ?? [:])["savedSearches"] == nil, "the copy became the room's")
            t.expectEqual(SavedSearches.all(d).map(\.term), ["outside"])
            clean()
        }
    }

    t.suite("Moving in the folder view") { t in
        t.test("a file or folder moves, one without a row by its path; a merged file does not") {
            t.expect(FolderMove.canMove(record("a", "Episode", path: "/m/a.mkv")))
            t.expect(FolderMove.canMove(record("f", "Folder", path: "/m/F", folder: true)))
            t.expect(FolderMove.canMove(record("/m/G", "Folder", path: "/m/G", folder: true)))
            t.expect(!FolderMove.canMove(.mergedFile(version: .init(itemId: "a", sourceId: "m", path: "/m/b.mkv", name: "b"), libraryId: nil)))
            t.expect(!FolderMove.canMove(record("x", "Video", path: nil)))
        }
        t.test("never into itself, below itself, or where everything already is") {
            let show = record("s", "Folder", path: "/m/Show", folder: true)
            let inner = record("i", "Folder", path: "/m/Show/Season 1/", folder: true)
            let other = record("o", "Folder", path: "/m/Other", folder: true)
            let file = record("e", "Episode", path: "/m/Show/e.mkv")
            t.expect(!FolderMove.canReceive(inner, moving: [show]))
            t.expect(!FolderMove.canReceive(show, moving: [show]))
            t.expect(!FolderMove.canReceive(show, moving: [file]))
            t.expect(FolderMove.canReceive(inner, moving: [file]))
            t.expect(FolderMove.canReceive(other, moving: [show, file]))
            t.expect(FolderMove.canReceive(record("/m/Stand", "Folder", path: "/m/Stand", folder: true), moving: [file]))
        }
        t.test("Show Details opens a title's page, a merged file its owner's, a plain folder none") {
            t.expectEqual(FolderMove.detailTarget(record("e", "Episode", path: "/m/e.mkv")), "e")
            t.expectEqual(FolderMove.detailTarget(record("f", "Folder", path: "/m/F", folder: true)), nil)
        }
        t.test("regression: a file in the icon view has a right-click menu, with its page and Move") {
            // A file click goes straight to the player, and its tile carried no menu at all.
            let cells = source("Sources/Lumiere/Library/FolderBrowserView+Cells.swift")
            t.expect(cells.contains("Button { play(entry) } label: {\n                fileCell(entry, height: height)\n            }\n            .buttonStyle(.plain)\n            // Its page and Move live here"))
            t.expect(cells.contains("showDetails: FolderMove.detailTarget(entry.item) == nil ? nil"))
            t.expect(cells.contains("moveTo: app?.client == nil || !FolderMove.canMove(entry.item) ? nil"))
            t.expect(source("Sources/Lumiere/Design/FolderCommands.swift").contains("QuickMoveMenu(quick: actions.quickMove, choose: moveTo)"))
        }
        t.test("a selection moves together, through the server's all-or-nothing route") {
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView.swift").contains("onMove: app?.client == nil ? nil : { beginBatchMove() }"))
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+Health.swift").contains("path: \"Lumiere/Items/Move\""))
            t.expect(ServerCompatibility.requiredLevel >= 32)
        }
    }

    t.suite("The folder view keeps its place") { t in
        // regression: leaving the folder view put it back at the top of the library (2026-12-16).
        t.test("regression: each library's folder and each folder's offset come back") {
            var memory = FolderPlaceMemory()
            memory.remember(path: [.init(id: "a", name: "A"), .init(id: "b", name: "B")], library: "lib")
            let wall = FolderPlaceMemory.key(library: "lib", folder: "b", layout: "icon")
            let list = FolderPlaceMemory.key(library: "lib", folder: "b", layout: "list")
            memory.remember(offset: 1840, for: wall)
            t.expectEqual(memory.path(library: "lib").map(\.id), ["a", "b"])
            t.expectEqual(memory.path(library: "other").count, 0)
            t.expectEqual(memory.offset(wall), 1840)
            t.expectEqual(memory.offset(list), nil)
        }
        t.test("bounded, oldest let go") {
            var memory = FolderPlaceMemory()
            for i in 0...FolderPlaceMemory.limit { memory.remember(offset: 1, for: "k\(i)") }
            t.expectEqual(memory.offset("k0"), nil)
            t.expectEqual(memory.offset("k\(FolderPlaceMemory.limit)"), 1)
        }
        t.test("the wall and the list both keep it") {
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+Wall.swift").contains("keepingPlace(ScrollView {"))
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView+List.swift").contains("keepingPlace(ScrollView {"))
            t.expect(source("Sources/Lumiere/Library/FolderBrowserView.swift").contains("pathChanged(initial:"))
        }
        // regression: column view came back on the right folder but every pane at its top (2026-12-16).
        t.test("regression: column view keeps each pane's place, and how far across") {
            let columns = source("Sources/Lumiere/Library/FolderBrowserView+Columns.swift")
            t.expect(columns.contains(".keepsPlace(columnKey(parentId),"))
            t.expect(columns.contains(".keepsPlace(columnKey(Self.acrossKey), axis: .horizontal"))
            t.expect(FolderPlaceMemory.key(library: "lib", folder: "b", layout: "column")
                     != FolderPlaceMemory.key(library: "lib", folder: "b", layout: "list"))
        }
    }
}
