import Foundation
import TestKit
import LumiereKit

@MainActor
func registerInPlaceTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func entry(_ id: String, _ name: String) -> LibraryEntry {
        let data = try! JSONSerialization.data(withJSONObject: ["Id": id, "Name": name, "Type": "Series"])
        let item = ItemRecord(from: try! JellyfinClient.decoder.decode(JellyfinItem.self, from: data),
                              serverId: "s", syncedAt: Date())
        return LibraryEntry(item: item, userData: nil)
    }
    t.suite("A changed title keeps its place") { t in
        t.test("regression: an identified title is swapped into its own slot, not re-sorted") {
            var list = [entry("a", "Alpha"), entry("b", "Beta"), entry("c", "Gamma")]
            // Identify renamed the middle one to a name that would sort first.
            let renamed = entry("b", "Aardvark")
            t.expect(InPlace.swap(renamed, in: &list))
            t.expectEqual(list.map(\.id), ["a", "b", "c"], "it stays second")
            t.expectEqual(list[1].item.name, "Aardvark", "and shows what Identify changed")
            t.expect(!InPlace.swap(entry("z", "Elsewhere"), in: &list), "a title not here is not added")
            t.expect(!InPlace.swap(renamed, in: &list), "unchanged: nothing to redraw")
        }
        t.test("regression: no list re-runs its whole query after Identify") {
            t.expect(!source("Sources/Lumiere/Search/SearchView+Actions.swift").contains("refreshRow: { _ in search() }"),
                     "Search re-ranked the identified title on its new name")
            t.expect(source("Sources/Lumiere/Search/SearchView+Actions.swift").contains("InPlace.swap(fresh, in: &localResults)"))
            for file in ["Sources/Lumiere/Home/HeroHomeView.swift", "Sources/Lumiere/Home/ClassicHomeView.swift",
                         "Sources/Lumiere/Home/HomeView.swift"] {
                t.expect(source(file).contains("model") && source(file).contains(".patch(itemId: id)"),
                         "\(file): the card in place, not a rebuild")
            }
            t.expect(!source("Sources/Lumiere/Library/FolderBrowserView+Cells.swift").contains("refreshRow: { _ in await load() }"),
                     "the folder re-sorted by the new name")
            t.expect(source("Sources/Lumiere/Home/HomeModel+Patch.swift").contains("swap(&topFilms)"),
                     "a card on a Top 10 row updates too")
        }
    }
}

@MainActor
func registerPictureCheckTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The player's picture check") { t in
        // regression: on a drive waking from sleep the file took 45 s to open;
        // three seconds after Play the log said NO PICTURE and "decode: Software"
        // for a film that then played in hardware (2026-12-05).
        t.test("regression: the check waits for the file to open, and names a slow open") {
            let transport = source("Sources/LumierePlayer/MPVEngine+Transport.swift")
            t.expect(transport.contains("self.cachedDuration <= 0"), "it waits for this file to open")
            t.expect(source("Sources/LumierePlayer/MPVEngine.swift").contains("cachedDuration = 0\n        command([\"loadfile\""),
                     "cleared per file, or the next episode looks open at once")
            t.expectNil(PictureCheck.slowOpenNote(.seconds(2)))
            t.expect(PictureCheck.slowOpenNote(.seconds(45))?.contains("45 s") == true)
        }
    }
}

@MainActor
func registerRoomScopeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("The two rooms never mix") { t in
        // regression: the room's Home showed the regular Continue Watching (76)
        // and Next Up (97), read while the database still answered for the
        // regular room (2026-12-07).
        t.test("regression: a read answering for the other room is never drawn") {
            t.expect(RoomScope.matches(inRoom: true, databaseRoom: ["p"]))
            t.expect(RoomScope.matches(inRoom: false, databaseRoom: []))
            t.expect(!RoomScope.matches(inRoom: true, databaseRoom: []), "the room's screen, the regular room's answers")
            t.expect(!RoomScope.matches(inRoom: false, databaseRoom: ["p"]), "and the other way: a privacy leak")
        }
        t.test("regression: the database is told before any screen sees the room change") {
            let privacy = source("Sources/Lumiere/AppModel+Privacy.swift")
            t.expect(!privacy.contains("setPrivateLibraryIds(") && !privacy.contains("setRoomLibraryIds("),
                     "regression: set one after the other, every query briefly answered for both rooms")
            guard let told = privacy.range(of: "await repository?.setScope(privateIds: showing ? [] : privateLibraryIds,"),
                  let flipped = privacy.range(of: "isShowingPrivateLibraries = showing") else {
                t.expect(false, "the switch's two steps are gone"); return
            }
            t.expect(told.lowerBound < flipped.lowerBound, "the screens learnt of the room before the database did")
        }
        t.test("regression: both Homes check the room and drop stale reads") {
            let room = source("Sources/Lumiere/Home/RoomHomeView.swift")
            t.expect(room.contains("RoomScope.matches(inRoom: true"), "the room's Home reads only in the room")
            t.expect(room.contains("guard mine == loadNumber else { return }"), "an earlier read landing last")
            t.expect(source("Sources/Lumiere/Home/HomeModel+Rebuild.swift").contains("RoomScope.matches(inRoom: inRoom"))
        }
        // regression: closing the player rebuilt Home's model, which always
        // started outside the room — it drew the regular room's remembered
        // Next Up (97) in the room and dropped every reload (2026-12-08).
        // regression: started to the menu bar, then opened, the private room was empty (2026-12-26).
        t.test("regression: a window that opens again does not start the app again, and Home reads the app's own repository") {
            let launch = source("Sources/Lumiere/AppModel+Launch.swift"), window = source("Sources/Lumiere/RootView.swift")
            t.expect(window.contains("await app.launchOnce()"))
            t.expect(!window.contains("restoreSession()") && !window.contains("app.start()"), "a window's task runs once for each opening")
            t.expect(launch.contains("if launch == nil {") && launch.contains("launch = Task {"), "and is cancelled with the window")
            let home = source("Sources/Lumiere/Home/HomeView.swift")
            t.expect(home.contains("self.model?.repository === repository") && home.contains("ObjectIdentifier(repository)"))
        }
        t.test("regression: a Home model made in the room knows it is in the room") {
            let model = source("Sources/Lumiere/Home/HomeModel.swift")
            t.expect(model.contains("init(repository: LibraryRepository, inRoom: Bool)"),
                     "a model told nothing assumed it was outside the room")
            t.expect(model.contains("self.inRoom = inRoom\n        showRememberedNextUp()"),
                     "the room must be known before the remembered list is read")
            let view = source("Sources/Lumiere/Home/HomeView.swift")
            t.expect(view.contains("HomeModel(repository: repository, inRoom: inRoom)"))
            // regression: the private libraries' cards and genres stayed on the regular
            // Home until its own were read (2026-12-27).
            let cleared = source("Sources/Lumiere/Home/HomeModel+Patch.swift").components(separatedBy: "func clearForRoomChange").last ?? ""
            for line in source("Sources/Lumiere/Home/HomeModel.swift").components(separatedBy: "\n") {
                guard line.range(of: #"^    var \w+: \[.*(LibraryEntry|CardItem)"#, options: .regularExpression) != nil,
                      let name = line.split(separator: " ").dropFirst().first?.dropLast() else { continue }
                t.expect(cleared.contains("\(name) = []"), "\(name) is kept from the other room")
            }
            t.expect(view.contains("if model.inRoom != inRoom { model.clearForRoomChange(inRoom: inRoom) }"),
                     "a kept model that missed the switch")
        }
        t.test("regression: the remembered Next Up is the regular room's, shown only there") {
            let patch = source("Sources/Lumiere/Home/HomeModel+Patch.swift")
            t.expect(patch.contains("RoomScope.matches(inRoom: false, databaseRoom: await self.repository.roomLibraryIds)"))
            t.expect(patch.contains("await self.repository.visible(read)"), "server-derived ids go through visible")
        }
    }
}

@MainActor
func registerTileScaleTests(_ t: TestRunner) {
    t.suite("Folder thumbnails follow the slider") { t in
        // regression: a folder's videos ignored the tile slider (2026-12-07).
        t.test("regression: video thumbnails grow and shrink with the slider") {
            let small = TileScale.fileWidth(tile: 100, defaultTile: 170, card: 448)
            let large = TileScale.fileWidth(tile: 260, defaultTile: 170, card: 448)
            t.expect(small < 448 && large > 448, "small \(small), large \(large)")
            let root = URL(fileURLWithPath: #filePath)
                .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
            let view = (try? String(contentsOf: root.appendingPathComponent(
                "Sources/Lumiere/Library/FolderBrowserView.swift"), encoding: .utf8)) ?? ""
            t.expect(view.contains("TileScale.fileWidth(tile: tileWidth"), "the wall's files use the slider")
        }
        t.test("at the slider's default a thumbnail is still the home card's width") {
            t.expectEqual(TileScale.fileWidth(tile: 170, defaultTile: 170, card: 448), 448)
        }
    }
}
