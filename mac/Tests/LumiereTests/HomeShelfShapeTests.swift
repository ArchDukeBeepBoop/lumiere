import Foundation
import LumiereKit
import TestKit

@MainActor
func registerHomeShelfShapeTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Home's shelves vary in shape") { t in
        let page: [HomeSection] = [
            .spotlight, .continueWatching, .nextUp, .becauseYouWatched, .latest(libraryId: "a"), .topAnime,
            .latest(libraryId: "b"), .latest(libraryId: "c"), .genres, .forgotten,
        ]
        func shapes(_ sections: [HomeSection], varied: Bool = true) -> [ShelfShape] {
            sections.filter(HomeShelfShapes.takesTurns).map { HomeShelfShapes.shape(for: $0, in: sections, varied: varied) }
        }
        // regression: every shelf but Continue Watching and Next Up was a row of posters (2026-12-19).
        t.test("regression: a library keeps its card; mixed shelves take turns, and a Top 10 counts as posters") {
            t.expectEqual(shapes(page), [.ticket, .ticket, .ticket, .ticket, .poster])
            t.expectEqual(shapes([.becauseYouWatched, .forgotten, .finishSeason]), [.ticket, .poster, .ticket])
            t.expectEqual(shapes([.latest(libraryId: "a"), .topAnime, .forgotten]), [.ticket, .ticket])
        }
        t.test("a shelf that is not drawn does not leave two alike together") {
            let without = page.filter { $0 != .latest(libraryId: "b") }
            t.expectEqual(shapes(without), [.ticket, .ticket, .ticket, .poster])
        }
        t.test("rankings and the rows of stills are never tickets") {
            for section in [HomeSection.topAnime, .nextUp, .continueWatching] {
                t.expectEqual(HomeShelfShapes.shape(for: section, in: page, varied: true), .poster)
            }
        }
        t.test("switched off, every shelf is posters; the switch follows the room") {
            t.expect(shapes(page, varied: false).allSatisfy { $0 == .poster })
            t.expect(Preference.homeVariedShelves.defaultValue)
            t.expect(RoomPreferences.keys.contains(Preference.homeVariedShelves.name))
        }
        // regression: 267 titles have a poster and no landscape picture, and came up
        // empty as wide cards (2026-12-24).
        t.test("regression: a ticket is drawn from the poster, and a wide card falls back to it") {
            let ticket = source("Sources/Lumiere/Design/Cards/StyledCard.swift") + source("Sources/Lumiere/Design/Cards/CardFace.swift")
            t.expect(ticket.contains(".poster(for: entry") && !ticket.contains(".backdrop(for:"))
            t.expect(source("Sources/Lumiere/Design/WideCard.swift").contains("PosterPlate(request: poster"))
            t.expect(!source("Sources/Lumiere/Home/ShapedShelfCards.swift").contains("WideCard("))
        }
        t.test("a ticket keeps the room's rules: covers held back, words hidden until pointed at") {
            let ticket = source("Sources/Lumiere/Design/Cards/StyledCard.swift") + source("Sources/Lumiere/Design/Cards/CardFace.swift")
            t.expect(ticket.contains(".coverHeldBack(") && ticket.contains("RoomLook.showsTitle("))
            t.expect(ticket.contains("MetadataContextMenu(actions: metadata)"))
        }
        t.test("both layouts draw their shelves through the one shaped row") {
            t.expect(source("Sources/Lumiere/Home/HeroHomeView+Rows.swift").contains("ShapedShelf("))
            t.expect(source("Sources/Lumiere/Home/ClassicHomeView+Rows.swift").contains("ShapedShelf("))
            t.expect(source("Sources/Lumiere/Home/ShapedShelfCards.swift").contains("metadata: row.metadata(entry)"))
        }
    }
}

@MainActor
func registerLaunchStepTests(_ t: TestRunner) {
    t.suite("Launch steps") { t in
        // regression: two 46-second launches left no trace of which step held them (2026-12-19).
        t.test("regression: a slow launch step names itself; a quick one says nothing") {
            t.expectEqual(LaunchSteps.line("privacy", seconds: 0.4), nil)
            t.expectEqual(LaunchSteps.line("opening the cache", seconds: 45.2),
                          "[launch] slow step: opening the cache took 45.2s")
            // Opening the cache is the relaunch's own; the rest is shared with a fresh sign-in.
            let start = ["AppModel", "AppModel+Opening"].map { file in
                (try? String(contentsOfFile: #filePath.replacingOccurrences(
                    of: "Tests/LumiereTests/HomeShelfShapeTests.swift", with: "Sources/Lumiere/\(file).swift"),
                    encoding: .utf8)) ?? ""
            }.joined()
            for step in ["opening the cache", "privacy", "reading the libraries"] {
                t.expect(start.contains("launchStep(\"\(step)\")"), "\(step) is timed")
            }
        }
    }
}
