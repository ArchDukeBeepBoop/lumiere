import Foundation
import LumiereKit
import TestKit

/// Settings, progress lines and requests: whatever names a library or a title says it only
/// in its own room (2026-12-27).
@MainActor
func registerRoomNamesTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func files(in folder: String) -> [(name: String, text: String)] {
        let base = root.appendingPathComponent(folder)
        let found = FileManager.default.enumerator(at: base, includingPropertiesForKeys: nil)?.allObjects as? [URL] ?? []
        return found.filter { $0.pathExtension == "swift" }.map { ($0.lastPathComponent, (try? String(contentsOf: $0, encoding: .utf8)) ?? "") }
    }

    t.suite("Names on screen stay in their room") { t in
        // regression: nine Settings cards and the sync panel listed the private libraries by name
        // with the room closed.
        t.test("regression: a page that lists every library asks which it may name") {
            /// Where `app.libraries` is read without drawing a name, and how often.
            let fine: [String: Int] = [
                "PrivateLibrariesCard.swift": 1,  // counts them, through UnnamedLibraries
                "SyncPanel.swift": 2,             // what is scanned
                "SyncPanel+Options.swift": 1,     // how many are ticked
                "ShellView.swift": 1,             // whether there are any
                "ShellView+Sections.swift": 3, "ShellView+Launch.swift": 1, // the library already open
                "PillSidebar.swift": 1,           // when to read the genres again
                "WhatsNew.swift": 1,              // whether there are any
            ]
            let pages = files(in: "Sources/Lumiere/Settings") + files(in: "Sources/Lumiere/Shell") + files(in: "Sources/Lumiere/Setup")
            t.expect(pages.count > 60, "the folders moved: point this test at them")
            for page in pages {
                let uses = page.text.components(separatedBy: "app.libraries").count - 1
                t.expect(uses <= fine[page.name] ?? 0, "\(page.name) reads app.libraries \(uses) times: use nameableLibraries, or say here why not")
            }
            for page in ["Settings/PrivateLibrariesCard.swift", "Setup/ServerLibraryEditor.swift", "Setup/SetupGuide+Pages.swift"] {
                let text = source("Sources/Lumiere/" + page)
                t.expect(text.contains("UnnamedLibrariesRow(count:") && text.contains("_unnamed = State(initialValue: UnnamedLibraries(app))"), page)
            }
            for page in ["Settings/AnimeFranchisesCard.swift", "Settings/LocalFoldersCard.swift"] {
                t.expect(source("Sources/Lumiere/" + page).contains("filter { app.mayName(libraryId: $0.id) }"), page)
            }
        }
        // regression: it listed the room's recent files, opened its folders with the room
        // closed, and kept the last folder on the disk.
        t.test("regression: On This Computer asks before it lists, opens or remembers") {
            let model = source("Sources/Lumiere/Computer/ComputerModel.swift")
            t.expect(model.contains("if !RoomChrome.isOpen { UserDefaults.standard.set("), "the last folder")
            t.expect(model.contains("withoutPrivateFiles(\n                Self.recentRows("), "what was opened lately")
            t.expect(model.contains("else { throw PrivateFolder() }"), "the folder itself")
            let forget = source("Sources/Lumiere/Computer/OpenRecents.swift").components(separatedBy: "func forget(_ urls: Set<URL>)").dropFirst().first ?? ""
            t.expect(forget.components(separatedBy: "\n    }\n").first?.contains("forKey: datesKey") == true, "the date names the file too")
            for page in files(in: "Sources/Lumiere") {
                t.expect(!page.text.contains("= LocalLibrary.openedLibraryId"), "\(page.name): there are two such lists, ask isOpenedFiles")
            }
        }
        t.test("regression: the Dock menu asks for the room again after it has read") {
            let menu = source("Sources/Lumiere/Shell/DockMenu.swift").components(separatedBy: "resumeEntries(limit: 6)").dropFirst().first ?? ""
            t.expect(menu.contains("guard !app.isShowingPrivateLibraries, !RoomChrome.isOpen else { entries = []; return }"))
        }
        t.test("regression: a line that names the library being read asks first") {
            t.expectEqual(PrivateList.shownName("Films", hidden: ["Quiet Shelf"]), "Films")
            t.expectEqual(PrivateList.shownName("Quiet Shelf", hidden: ["Quiet Shelf"]), "A private library")
            for page in files(in: "Sources/Lumiere") {
                for line in page.text.components(separatedBy: "\n") where line.contains("progress.libraryName") || line.contains("$0.libraryName") || line.contains("scan.Library") {
                    t.expect(line.contains("shownLibraryName"), "\(page.name): \(line.trimmingCharacters(in: .whitespaces))")
                }
            }
            t.expect(source("Sources/Lumiere/AppModel+Sync.swift").contains("failures.map(shownLibraryName)"), "the offline banner")
            t.expect(source("Sources/Lumiere/Shell/SyncPanel.swift").contains("app.shownScanError(error)"), "why a scan failed has the folder in it")
        }
        t.test("regression: what the server answers for one room is asked for that room") {
            let asks = ["JellyfinClient+CollectionSuggestions.swift", "JellyfinClient+Overview.swift", "JellyfinClient+Removal.swift"]
            for file in asks { t.expect(source("Sources/LumiereKit/Jellyfin/" + file).contains("query: Self.roomQuery(room)"), file) }
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+SmartCollections.swift")
                .contains("\"Lumiere/SmartCollections/Choices\", query: Self.roomQuery(room))"))
            t.expect(source("Sources/Lumiere/Library/SmartCollectionsSheet.swift").contains("client.smartChoices(room: room)"))
            t.expect(source("Sources/Lumiere/Settings/LibraryOverviewCard.swift").contains("libraryOverview(room: app.isShowingPrivateLibraries)"))
            t.expect(source("Sources/Lumiere/Settings/RemovedItemsCard.swift").contains("removedItems(room: app.isShowingPrivateLibraries)"))
        }
        // regression: a link on any web page could open a private title's page, or with
        // "play:" in it start the film.
        t.test("regression: a link from outside opens nothing of the room's") {
            let shell = source("Sources/Lumiere/Shell/ShellView.swift")
            let link = shell.components(separatedBy: ".onOpenURL").last?.components(separatedBy: ".onReceive").first ?? ""
            t.expect(link.contains("openLinked(id: id)") && !link.contains("NotificationCenter"))
            t.expect(source("Sources/Lumiere/Shell/ShellView+Detail.swift").contains("isPrivateTitle(id) != false"))
        }
    }

    t.suite("The list of private libraries") { t in
        // regression: a Mac without the list, a new one or one whose settings were lost, sent the
        // server an empty one at launch: every phone, TV and headset would have shown them.
        t.test("regression: a Mac never told what is private takes the server's list, and sends none") {
            t.expect(!PrivateList.isOurs(list: nil, madeFor: nil, server: "s1"), "nothing kept is not an empty list")
            t.expect(PrivateList.isOurs(list: "", madeFor: "s1", server: "s1"), "none private, on purpose")
            t.expect(PrivateList.isOurs(list: "a", madeFor: nil, server: "s1"), "from before the server was noted")
            t.expect(!PrivateList.isOurs(list: "a", madeFor: "s1", server: "s2"), "another server's ids mean nothing here")
            let model = source("Sources/Lumiere/AppModel+Privacy.swift")
            let apply = model.components(separatedBy: "func applyPrivacy() async {").last ?? ""
            t.expect(apply.trimmingCharacters(in: .whitespacesAndNewlines).hasPrefix("hidePrivateNamesInLog()\n        await adoptPrivateList()"), "asked before anything is drawn")
            guard let send = apply.range(of: "keepTelling(privateLibraries: ids"), let rule = apply.range(of: "guard !isDemo, hasPrivateList") else {
                t.expect(false, "the list is sent without asking whose it is"); return
            }
            t.expect(rule.lowerBound < send.lowerBound)
            t.expect(source("Sources/LumiereKit/Jellyfin/JellyfinClient+Privacy.swift").contains("func privateLibraries() async -> Set<String>?"),
                     "no answer must stay apart from none")
        }
    }

    t.suite("Leaving the room") { t in
        // regression: a film playing in Picture in Picture went on after the room closed, and
        // the window could be captured again while the room's page was still on it.
        t.test("regression: the film stops first, and the covers come off last") {
            let model = source("Sources/Lumiere/AppModel+Room.swift")
            let leave = (model.components(separatedBy: "func leaveRoom()").last ?? "").components(separatedBy: "\n    }\n").first ?? ""
            let order = ["closeFilm()", "RoomPreferences.leave()", "RoomChrome.apply(inRoom: false)",
                         "await setShowingPrivateLibraries(false)", "RoomChrome.uncover()", "NowPlaying.shared.inRoom = false"]
            let places = order.map { leave.range(of: $0)?.lowerBound }
            t.expect(places.allSatisfy { $0 != nil }, "a step is gone")
            let found = places.compactMap { $0 }
            t.expect(found == found.sorted(), "out of order")
            let hide = (model.components(separatedBy: "forName: .roomHideKeyPressed").last ?? "")
            guard let out = hide.range(of: "NSApp.hide(nil)"), let close = hide.range(of: "hideNow()") else {
                t.expect(false, "the hide key"); return
            }
            t.expect(out.lowerBound < close.lowerBound, "⌃⌘H left the window up until the pages had changed")
            t.expect(source("Sources/Lumiere/AppModel+RoomGuards.swift").contains("guard RoomChrome.isCovered"))
        }
        t.test("regression: a message naming a title goes with the room") {
            let model = source("Sources/Lumiere/AppModel+Privacy.swift")
            let show = model.components(separatedBy: "isShowingPrivateLibraries = showing").last ?? ""
            for line in ["transientMessage = nil", "transientUndo = nil", "pendingRoute = .home"] {
                t.expect(show.contains(line), line)
            }
        }
        t.test("regression: behind other apps the room closes when its time is up, never on a film") {
            func closes(_ minutes: Int, _ away: TimeInterval, playing: Bool = false, room: Bool = true) -> Bool {
                RoomExposure.closesWhenIdle(inRoom: room, minutes: minutes, away: away, isPlaying: playing)
            }
            t.expect(closes(5, 301) && !closes(5, 299))
            t.expect(closes(0, 1), "At Once")
            t.expect(!closes(-1, 9_999), "Never")
            t.expect(!closes(5, 301, playing: true) && !closes(5, 301, room: false))
            t.expect(source("Sources/Lumiere/AppModel+Room.swift").contains("self?.waitBehindOtherApps()"))
        }
        // regression: changing the room's colours in Settings from outside it left the app dark.
        t.test("regression: the app's own appearance is put back, however often it is asked") {
            var look = BorrowedAppearance<String>()
            t.expectEqual(look.next(current: "light", room: "dark", inRoom: false), "light")
            t.expectEqual(look.next(current: "light", room: "dark", inRoom: true), "dark")
            t.expectEqual(look.next(current: "dark", room: "dark", inRoom: true), "dark")
            t.expectEqual(look.next(current: "dark", room: "dark", inRoom: false), "light")
            t.expectEqual(look.next(current: nil, room: "dark", inRoom: false), nil)
        }
    }

    t.suite("A private film outside the window") { t in
        t.test("regression: Control Center and Recent Items ask about the film, not only the room") {
            t.expect(!RoomExposure.recordsRecentFile(remembers: true, inRoom: false, mayName: false), "opened from Finder with the room closed")
            t.expect(source("Sources/Lumiere/AppModel+Open.swift").contains("mayName: await repository.mayName(file: url)"))
            let now = source("Sources/Lumiere/Player/NowPlaying.swift")
            t.expect(now.contains("masksNowPlaying(inRoom: inRoom || (hasFilm && filmIsPrivate)"))
            t.expect(now.contains("private var filmIsPrivate = true"), "yes until known")
            t.expect(now.contains("self?.artworkFor == id"), "a slow picture landed on the film that followed")
        }
        t.test("regression: a still from a private film is not named after it") {
            let day = Date(timeIntervalSince1970: 1_798_000_000)
            let zone = TimeZone(identifier: "UTC")!
            let hidden = RoomExposure.stillName(title: "Quiet Title", moment: "1:02:03", isPrivate: true, now: day, zone: zone)
            t.expect(!hidden.contains("Quiet") && hidden.hasPrefix("Lumiere 2026-") && hidden.hasSuffix(".png"), hidden)
            t.expectEqual(RoomExposure.stillName(title: "A/B", moment: "1:02:03", isPrivate: false, now: day, zone: zone), "A-B 1.02.03.png")
        }
        // regression: the menu's Save Screenshot was off in the room and the sidebar's Still was not.
        t.test("regression: every way to take a still keeps the room's rule") {
            let player = source("Sources/Lumiere/Player/PlayerModel+MenuExtras.swift")
            t.expectEqual(player.components(separatedBy: "guard !Self.capturesAreOff else").count - 1, 2)
            t.expect(source("Sources/Lumiere/Menu/PlaybackMenuController+Extras.swift").contains("PlayerModel.capturesAreOff"))
            t.expect(source("Sources/Lumiere/Player/PlayerSidebar+Playback.swift").contains(".disabled(PlayerModel.capturesAreOff)"))
            t.expect(source("Sources/Lumiere/Player/PictureInPicture.swift").contains("RoomChrome.cover(panel)\n        panel.orderFrontRegardless()"),
                     "Picture in Picture never comes to the front, so nothing else covers it in time")
        }
        t.test("regression: a film's list of linked files goes with the film") {
            t.expect(source("Sources/LumierePlayer/MPVEngine.swift").contains("forgetLinkedPlaylist()\n        if request.linkedFiles.isEmpty {"))
            let stop = source("Sources/LumierePlayer/MPVEngine+Transport.swift").components(separatedBy: "public func stop() async {").last ?? ""
            t.expect(stop.contains("forgetLinkedPlaylist()"))
        }
    }
}
