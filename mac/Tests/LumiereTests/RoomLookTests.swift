import Foundation
import TestKit
import LumiereKit

/// The private room's own look, and the old one kept as a choice.
@MainActor
func registerRoomLookTests(_ t: TestRunner) {
    t.suite("Private room look") { t in
        t.test("regression: the room opens on its own browser by default, not the main Home greyed") {
            t.expectEqual(Preference.roomLook.defaultValue, RoomLook.discreet.rawValue)
            t.expect(RoomLook.usesRoomHome(inRoom: true, look: .discreet))
        }
        t.test("the older look stays a choice, and outside the room Home is untouched") {
            t.expect(!RoomLook.usesRoomHome(inRoom: true, look: .classic))
            t.expect(!RoomLook.usesRoomHome(inRoom: false, look: .discreet))
        }
        t.test("regression: titles in the room are hidden until pointed at, and only there") {
            t.expect(!RoomLook.showsTitle(inRoom: true, look: .discreet, hidesTitles: true, isHovering: false))
            t.expect(RoomLook.showsTitle(inRoom: true, look: .discreet, hidesTitles: true, isHovering: true))
            t.expect(RoomLook.showsTitle(inRoom: false, look: .discreet, hidesTitles: true, isHovering: false))
            t.expect(RoomLook.showsTitle(inRoom: true, look: .classic, hidesTitles: true, isHovering: false))
            t.expect(RoomLook.showsTitle(inRoom: true, look: .discreet, hidesTitles: false, isHovering: false))
        }
        t.test("regression: the system-wide hide key is held only while the room is open") {
            t.expect(RoomLook.holdsGlobalHideKey(inRoom: true, enabled: true))
            t.expect(!RoomLook.holdsGlobalHideKey(inRoom: false, enabled: true))
            t.expect(!RoomLook.holdsGlobalHideKey(inRoom: true, enabled: false))
        }
        let root = URL(fileURLWithPath: #filePath)
            .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
        let room = (try? String(contentsOf: root.appendingPathComponent("Sources/Lumiere/Home/RoomHomeView.swift"),
                                encoding: .utf8)) ?? ""
        t.test("regression: Identify reaches the room — every cover there carries the shared menu") {
            let cards = room.components(separatedBy: "PosterCard(").count - 1
            let menus = room.components(separatedBy: "metadata: actions(").count - 1
            t.expect(cards > 0 && menus == cards, "\(cards) covers, \(menus) with the menu")
        }
        t.test("regression: Identify reaches Downloaded, whose covers carry the shared menu with Remove Download in it") {
            let page = (try? String(contentsOf: root.appendingPathComponent(
                "Sources/Lumiere/Library/DownloadedView+Cards.swift"), encoding: .utf8)) ?? ""
            let cards = page.components(separatedBy: "PosterCard(").count + page.components(separatedBy: "StyledCard(").count - 2
            t.expect(cards > 0 && page.components(separatedBy: "metadata: actions(for: entry)").count - 1 == cards)
            // A show's card has the show's own id, which no download has.
            let view = (try? String(contentsOf: root.appendingPathComponent(
                "Sources/Lumiere/Library/DownloadedView.swift"), encoding: .utf8)) ?? ""
            t.expect(view.contains("groups?.shows.first { $0.id == id }?.episodes.map(\\.id) ?? [id]"))
            t.expect(!page.contains(".contextMenu"))
        }
        t.test("regression: Identify in the room redraws the poster: the room's wall re-reads after a menu command") {
            let home = (try? String(contentsOf: root.appendingPathComponent(
                "Sources/Lumiere/Home/HomeView.swift"), encoding: .utf8)) ?? ""
            let refresh = home.components(separatedBy: "refreshRow:").dropFirst().first ?? ""
            t.expect(refresh.prefix(120).contains("roomReload += 1"))
            t.expect(home.contains("reloadToken: roomReload"))
            t.expect(room.contains("-\\(reloadToken)\")"))
        }
        t.test("regression: Random in the room plays at once rather than opening a page") {
            let pick = room.components(separatedBy: "func pickRandom").last ?? ""
            t.expect(pick.contains("nowPlayingItemId = entry.id"))
            t.expect(!pick.contains(".openDetail"))
        }
        t.test("regression: the room filters by Recent, Continue Watching and each of its libraries") {
            let options = RoomFilter.options(libraries: [("a", "One"), ("b", "Two"), ("c", "Three")])
            t.expectEqual(options.map(\.title), ["Recent", "Continue Watching", "Collections", "Playlists", "One", "Two", "Three"])
            t.expectEqual(options.compactMap(\.libraryId), ["a", "b", "c"])
        }
        t.test("regression: the room's collections have a place of their own, with its own smart collections") {
            t.expect(RoomFilter.options(libraries: []).contains(.collections))
            t.expectNil(RoomFilter.collections.libraryId, "collections gathers the whole room")
            let source = { (path: String) in
                (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
            }
            let home = source("Sources/Lumiere/Home/RoomHomeView.swift")
            t.expect(home.contains("entries(types: [.boxSet]"), "the tab lists collections")
            t.expect(home.contains("SmartCollectionsSheet(client: client, roomLibraryId:"), "the sheet opens in room mode")
            let sheet = source("Sources/Lumiere/Library/SmartCollectionsSheet.swift")
            t.expect(sheet.contains("smartIdeas(room: room)") && sheet.contains("smartCollections(room: room)"),
                     "the room asks for its own ideas and lists only its own collections")
            t.expect(sheet.contains("room: roomLibraryId != nil)"), "a save in the room is kept in the room")
            let shelves = source("Sources/Lumiere/Home/RoomHomeView+Shelves.swift")
            t.expect(home.contains("if filter == .recent { shelves }"), "regression: the room's Home shows its shelves")
            t.expect(shelves.contains("roomShelf(\"Collections\"") && shelves.contains("roomShelf(\"Playlists\""),
                     "regression: a Collections shelf and a Playlists shelf, as asked — not only tabs")
            t.expect(shelves.contains("{ filter = .collections }") && shelves.contains("{ filter = .playlists }"),
                     "each shelf's See All opens its tab")
            t.expectEqual(JellyfinClient.roomQuery(true).first?.value, "private")
            t.expect(JellyfinClient.roomQuery(false).isEmpty)
        }
        t.test("regression: the room still opens on Recent, never on Continue Watching") {
            t.expectEqual(RoomFilter.initial, .recent)
        }
        t.test("chips lead with the best-stocked and never offer an empty one") {
            let chips = RoomLook.chips([
                GenreTally(name: "B", count: 3), GenreTally(name: "A", count: 3),
                GenreTally(name: "Z", count: 0), GenreTally(name: "C", count: 9),
            ], limit: 3)
            t.expectEqual(chips.map(\.name), ["C", "A", "B"])
        }
    }
}

/// Where a poster came from, and which site's wins.
@MainActor
func registerPosterSourceTests(_ t: TestRunner) {
    t.suite("Poster source") { t in
        t.test("regression: a cover's menu names the poster's site") {
            t.expectEqual(PosterSource.label("AniList"), "Poster from AniList")
            t.expectEqual(PosterSource.label("TMDB"), "Poster from TMDB")
            t.expectEqual(PosterSource.label("Identify"), "Poster chosen in Identify")
        }
        t.test("no answer from the server is no label, never a wrong one") {
            t.expectNil(PosterSource.label(nil))
            t.expectNil(PosterSource.label(""))
        }
        t.test("regression: the server's field reaches the cache") {
            let json = #"{"Id":"a","Name":"x","Type":"Series","LumierePosterSource":"AniList"}"#
            let item = try? JSONDecoder().decode(JellyfinItem.self, from: Data(json.utf8))
            t.expectEqual(item?.lumierePosterSource, "AniList")
            t.expectEqual(item.map { ItemRecord(from: $0, serverId: "s", syncedAt: Date()).posterSource } ?? nil, "AniList")
        }
        t.test("the two sites are exactly what the server accepts") {
            t.expectEqual(PosterSource.Site.allCases.map(\.rawValue), ["TMDB", "AniList"])
        }
    }
}
