import Foundation
import TestKit
import LumiereKit

/// Guards for work whose undoing would be silent: no crash, no failing build,
/// just a feature quietly gone. Each reads the source for the one line that
/// keeps it, as `NoTrickplayTests` does, and says in its name what breaks.
@MainActor
func registerSessionGuardTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }

    t.suite("Guards: menus on every cover") { t in
        // Identify went missing twice by a cover drawn without the shared menu:
        // the room's Home (2026-11-25) and Downloaded. A new cover must carry
        // `metadata:` or be listed here with the reason it does not.
        let exempt: [String: String] = [
            "Library/LibraryGridView+Batch.swift": "selection mode: a click selects",
            "Library/FavouritesView.swift": "selection mode branch; the other branch carries it",
            "Library/AddCollectionItemsSheet.swift": "a picker inside a sheet",
            "Detail/DetailView+Sections.swift": "carries the same commands in its own .contextMenu",
        ]
        t.test("regression: every PosterCard carries the shared menu, Identify in it") {
            let dir = root.appendingPathComponent("Sources/Lumiere")
            let files = FileManager.default.enumerator(at: dir, includingPropertiesForKeys: nil)?
                .compactMap { $0 as? URL }.filter { $0.pathExtension == "swift" } ?? []
            var missing: [String] = []
            for file in files {
                let rel = file.path.replacingOccurrences(of: dir.path + "/", with: "")
                guard exempt[rel] == nil, let text = try? String(contentsOf: file, encoding: .utf8) else { continue }
                let calls = text.components(separatedBy: "PosterCard(").dropFirst()
                for call in calls where !call.hasPrefix("entry: LibraryEntry") {
                    let head = call.split(separator: "\n", omittingEmptySubsequences: false).prefix(8).joined()
                    if !head.contains("metadata:") && !head.contains("struct PosterCard") { missing.append(rel) }
                }
            }
            t.expect(!files.isEmpty, "found no sources to check")
            t.expect(missing.isEmpty, "covers without the menu: \(missing)")
        }
    }

    t.suite("Guards: the private room") { t in
        t.test("regression: entering and leaving the room takes and gives back ⌃⌘H") {
            let room = source("Sources/Lumiere/AppModel+Room.swift")
            t.expect(room.contains("RoomHideKey.update(inRoom: true)"))
            t.expect(room.contains("RoomHideKey.update(inRoom: false)"))
            t.expect(room.contains(".roomHideKeyPressed"), "the key's press must reach hideNow")
        }
        t.test("regression: Home becomes the room's own browser in the room") {
            let home = source("Sources/Lumiere/Home/HomeView.swift")
            t.expect(home.contains("RoomLook.usesRoomHome(") && home.contains("RoomHomeView("))
        }
        t.test("regression: a cover's title follows the room's rule and keeps its space") {
            let card = source("Sources/Lumiere/Design/Cards.swift")
            t.expect(card.contains("RoomLook.showsTitle("))
            t.expect(card.contains("labels.opacity(titleShown ? 1 : 0)"), "hiding must not move the wall")
        }
        t.test("the room's choices stay on by default, as the Director set them") {
            t.expect(Preference.roomHidesTitles.defaultValue)
            t.expect(Preference.roomGlobalHideKey.defaultValue)
            t.expect(Preference.roomMasksNowPlaying.defaultValue)
        }
        t.test("regression: Control Center never names what plays in the room") {
            t.expect(RoomLook.masksNowPlaying(inRoom: true, enabled: true))
            t.expect(!RoomLook.masksNowPlaying(inRoom: false, enabled: true))
            t.expect(!RoomLook.masksNowPlaying(inRoom: true, enabled: false))
            let now = source("Sources/Lumiere/Player/NowPlaying.swift")
            t.expect(now.contains("masked ? \"Lumiere\" : model.title"), "the title goes out masked")
            t.expect(now.contains("if !masked {"), "no picture or episode line in the room")
            let room = source("Sources/Lumiere/AppModel+Room.swift")
            t.expect(room.contains("NowPlaying.shared.inRoom = true"), "entering the room masks it")
            t.expect(room.contains("NowPlaying.shared.inRoom = false"), "leaving unmasks it")
        }
    }

    t.suite("Guards: navigation") { t in
        t.test("regression: an episode opened from the keyboard, Dock or widget opens its show") {
            let shell = source("Sources/Lumiere/Shell/ShellView.swift")
            t.expect(shell.contains("await openDetail(id: id)"), "openDetail must resolve the entry")
            t.expect(!shell.contains("path.append(DetailRoute(itemId: id))"), "a bare id skips forEntry")
            t.expect(source("Sources/Lumiere/Shell/ShellView+Detail.swift").contains("route = .forEntry(entry)"))
        }
    }

    t.suite("Guards: people follow the room") { t in
        t.test("regression: people search and starred people are scoped to the room") {
            let inRoom = PeopleScope.query(room: ["b", "a"], privateIds: ["a", "b"])
            t.expectEqual(inRoom.map(\.name), ["LibraryIds"])
            t.expectEqual(inRoom.first?.value, "a,b")
            let outside = PeopleScope.query(room: [], privateIds: ["p"])
            t.expectEqual(outside.map(\.name), ["ExcludeLibraryIds"])
            t.expect(PeopleScope.query(room: [], privateIds: []).isEmpty, "nothing private: everyone")
            let names = source("Sources/LumiereKit/Library/LibraryRepository+NameSearch.swift")
            t.expect(names.contains("searchPeople(term, scope: peopleScope())"), "search must send the scope")
            t.expect(names.contains("favouritePeople(scope: peopleScope())"), "Favourites must send the scope")
            t.expect(!source("Sources/Lumiere/Library/FavouritePeople.swift").contains("client.favouritePeople("),
                     "the view must go through the repository's scoped list")
        }
    }

    t.suite("Guards: no answer is not nothing") { t in
        t.test("regression: signing out ends the sign-in on the server, and a refused one is said") {
            t.expect(source("Sources/Lumiere/AppModel+Session.swift").contains("client.endOwnSignIn()"),
                     "the token stayed good for 90 days after signing out")
            t.expect(!source("Sources/Lumiere/Settings/AccountCard.swift").contains("try? await app.client?.signOutDevice"))
        }
        t.test("regression: See All pages keep what is on screen when a read fails or times out") {
            for page in ["NextUpBrowseView", "ResumeBrowseView"] {
                let text = source("Sources/Lumiere/Home/\(page).swift")
                t.expect(!text.contains("hiddenShelfIds()) ?? []"), "\(page): a failed read unhid dismissed shows")
                t.expect(text.contains("guard let hidden = try? await repository.hiddenShelfIds() else { return }"), page)
            }
            let nextUp = source("Sources/Lumiere/Home/NextUpBrowseView.swift")
            t.expect(!nextUp.contains("} ?? []).filter"), "a timeout emptied Next Up")
            for file in ["Home/HomeModel.swift", "Home/HomeModel+Refresh.swift", "Settings/RemovedItemsCard.swift",
                         "Settings/AccountCard.swift", "Settings/LocalFoldersCard.swift",
                         "Shell/DockMenu.swift", "Home/PinnedCollectionRows.swift"] {
                let text = source("Sources/Lumiere/" + file)
                t.expect(!text.isEmpty, file)
                for empty in ["hiddenShelfIds()) ?? []", "removedItems()) ?? []", "signedInDevices()) ?? []",
                              "localLibraries()) ?? []", "resumeEntries(limit: 6)) ?? []",
                              "collectionItems(collectionId: pin.id)) ?? []", "resumeLength)) ?? [])"] {
                    t.expect(!text.contains(empty), "regression: \(file) treats a failed read as empty")
                }
            }
            // regression (2026-12-06): a title's page re-reads on ten triggers, and a
            // moment's lost connection emptied its seasons, episodes, Related and
            // extras; Favourites, Downloads and On This Computer the same.
            let emptied: [(String, String)] = [
                ("Detail/DetailModel+Episodes.swift", "seasons = (try? await repository.seasons(seriesId: itemId)) ?? []"),
                ("Detail/DetailModel+Episodes.swift", "episodes = (try? await repository.episodes(seriesId: itemId, seasonId: seasonId)) ?? []"),
                ("Detail/DetailModel+Collections.swift", "collectionItems = (try? await repository.collectionItems(collectionId: itemId)) ?? []"),
                ("Detail/DetailModel+Collections.swift", "franchise = nil"),
                ("Detail/DetailModel.swift", "similar = (try? await repository.similarEntries(to: itemId)) ?? []"),
                ("Detail/DetailModel.swift", "extras = (try? await repository.extras(itemId: itemId)) ?? []"),
                ("Library/FavouritesView.swift", "entries = (try? await repository.favouriteEntries(limit: pageSize)) ?? []"),
                ("AppModel+Downloads.swift", "downloadRecords = (try? await downloads.records()) ?? []"),
                ("Computer/ComputerView.swift", "upNext = (try? await repository.localUpNext()) ?? []"),
            ]
            for (file, line) in emptied {
                let text = source("Sources/Lumiere/" + file)
                t.expect(!text.isEmpty && !text.contains(line), "regression: \(file) empties its list when a read fails")
            }
            t.expect(source("Sources/Lumiere/Detail/DetailModel+Episodes.swift")
                .contains("} else if episodes.first?.item.seasonId != seasonId {"),
                     "a failed read after a season switch must not show the last season's episodes")
            let resume = source("Sources/Lumiere/Home/ResumeBrowseView.swift")
            t.expect(resume.contains("guard let rows = fetched else { return }"), "a failed read emptied the page")
        }
    }

    t.suite("Guards: poster zoom") { t in
        t.test("regression: the library's poster zoom slider is on the toolbar, not hidden in the Filter menu") {
            let bar = source("Sources/Lumiere/Library/LibraryGridView+Toolbar.swift")
            t.expect(bar.contains("Spacer()\n\n                // On the toolbar"), "the slider sits on the toolbar row")
            t.expect(!bar.contains("Divider()\n            tileSizeControl"), "the slider must not go back into the menu")
            t.expect(source("Sources/Lumiere/Library/LibraryGridView+Empty.swift").contains("Slider("))
        }
    }

    t.suite("Guards: the library grid stays smooth") { t in
        t.test("regression: a re-sort keeps the old rows until the new page is in, read together") {
            let load = source("Sources/Lumiere/Library/LibraryGridView+Loading.swift")
            t.expect(!load.contains("entries = []"), "emptying the grid first was the blank flash")
            t.expect(load.contains("async let first = fetchPage(offset: 0, limit:"), "the page is read with the count")
            t.expect(load.contains("guard !isLoading, entries.count < total"), "no old-order page during a reload")
            t.expect(source("Sources/Lumiere/Library/LibraryGridView.swift").contains("let layout = gridLayout"),
                     "the body reads the cached layout, never regroups")
        }
    }

    t.suite("Guards: poster sources") { t in
        t.test("regression: the menu shows where the poster came from") {
            t.expect(source("Sources/Lumiere/Design/MetadataContextMenu.swift").contains("Text(posterLabel)"))
            t.expect(source("Sources/Lumiere/Design/EntryActions.swift")
                .contains("posterLabel: PosterSource.label(entry.item.posterSource)"))
        }
        t.test("regression: the bulk fill runs at launch and is marked done only once written") {
            t.expect(source("Sources/Lumiere/AppModel+Launch.swift").contains("fillPosterSourcesOnce()"))
            let fill = source("Sources/Lumiere/AppModel+PosterSources.swift")
            let written = fill.range(of: "try await repository.fillPosterSources")
            let marked = fill.range(of: "set(true, forKey: Self.posterSourcesFilledKey)")
            t.expect(written != nil && marked != nil && written!.lowerBound < marked!.lowerBound,
                     "a failed fetch must leave the flag unset so the next launch retries")
            let failure = fill.components(separatedBy: "} catch {").last ?? ""
            t.expect(!failure.contains("set(true"), "no answer is not done")
        }
    }

    // On 2026-12-29 a demo copy's window asked to sign in while it was filling, and a real password went in.
    t.suite("Guards: the demo library") { t in
        t.test("regression: a demo copy never asks for a password") {
            let page = source("Sources/Lumiere/RootView.swift")
            let demo = page.range(of: "} else if DemoFixtures.isEnabled {"), signIn = page.range(of: "SignInView(model:")
            t.expect(demo != nil && signIn != nil && demo!.lowerBound < signIn!.lowerBound)
        }
    }

    t.suite("Guards: cast and crew") { t in
        t.test("regression: the row is built from the episode on screen") {
            let credits = source("Sources/Lumiere/Detail/DetailModel+Credits.swift")
            t.expect(credits.contains("episode: isSeries ? (heroDetail?.people ?? []) : []"))
            t.expect(source("Sources/Lumiere/Detail/DetailView.swift")
                .contains("castShelf(model.credits, creditedTo: model.creditsSubtitle)"))
        }
    }
}
