import Foundation
import GRDB
import LumiereKit
import TestKit

/// The private room's shelves: shows as contact sheets, loose videos as frames (2026-12-25).
@MainActor
func registerContactSheetTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    /// Shows "show" (private) and "other" (not), with `count` episodes each, the first `watched` seen.
    func library(_ count: Int, watched: Int = 0) async throws -> (LibraryRepository, LibraryDatabase) {
        let (repository, database) = try makeRepository()
        for (show, library) in [("show", "private"), ("other", "lib")] {
            try insert(database, id: show, name: show, parentId: library)
            for n in 1...count {
                try insert(database, id: "\(show)\(n)", name: "\(show) \(n)", parentId: library, played: n <= watched)
            }
            try await database.writer.write { db in
                try db.execute(sql: "UPDATE item SET type = 'Series' WHERE id = ?", arguments: [show])
                for n in 1...count {
                    try db.execute(sql: """
                        UPDATE item SET type = 'Episode', seriesId = ?, indexNumber = ?, parentIndexNumber = 1 WHERE id = ?
                        """, arguments: [show, n, "\(show)\(n)"])
                }
            }
        }
        await repository.setScope(privateIds: [], roomIds: ["private"])
        return (repository, database)
    }
    func frames(_ repository: LibraryRepository) async throws -> [String]? {
        try await repository.contactSheets(showIds: ["show"])["show"]?.frames.map(\.id)
    }

    await t.suite("Contact sheets in the private room") { t in
        await t.test("a short show is on its card whole, in order") {
            let (repository, _) = try await library(3, watched: 3)
            let sheet = try await repository.contactSheets(showIds: ["show"])["show"]
            t.expectEqual(sheet?.frames.map(\.id), ["show1", "show2", "show3"])
            t.expectEqual(sheet?.more, 0)
            t.expectEqual(sheet?.columns, 2)
            t.expectEqual(sheet?.hasSpace, true, "three frames leave a square for the story")
            let (even, _) = try await library(4)
            t.expectEqual(try await even.contactSheets(showIds: ["show"])["show"]?.hasSpace, false)
            t.expect(source("Sources/Lumiere/Design/ContactCard.swift").contains("if sheet.hasSpace, column == sheet.columns - 1 { story }"))
        }
        await t.test("a longer one starts at the next to watch, and always fills the card") {
            let (part, _) = try await library(8, watched: 2)
            t.expectEqual(try await frames(part), ["show3", "show4", "show5", "show6"])
            t.expectEqual(try await part.contactSheets(showIds: ["show"])["show"]?.more, 4)
            let (nearlyDone, _) = try await library(8, watched: 7)
            t.expectEqual(try await frames(nearlyDone), ["show5", "show6", "show7", "show8"])
        }
        await t.test("specials and bonus material are not frames") {
            let (repository, database) = try await library(3)
            try await database.writer.write { db in
                try db.execute(sql: "UPDATE item SET parentIndexNumber = 0 WHERE id = 'show1'")
                try db.execute(sql: "UPDATE item SET extraType = 'Trailer' WHERE id = 'show2'")
            }
            t.expectEqual(try await frames(repository), ["show3"])
        }
        await t.test("a sheet never crosses rooms, asked for by id or not") {
            let (repository, _) = try await library(2)
            t.expectEqual(try await Set(repository.contactSheets(showIds: ["show", "other"]).keys), ["show"])
            await repository.setScope(privateIds: ["private"], roomIds: [])
            t.expectEqual(try await Set(repository.contactSheets(showIds: ["show", "other"]).keys), ["other"])
        }
    }
    t.suite("The private room's shelf shapes") { t in
        let page: [HomeSection] = [.continueWatching, .latest(libraryId: "v1"), .latest(libraryId: "shows"),
                                   .latest(libraryId: "v2"), .forgotten]
        func shape(_ section: HomeSection, varied: Bool = true) -> ShelfShape {
            HomeShelfShapes.roomShape(for: section, in: page, varied: varied) {
                $0 == .latest(libraryId: "v1") || $0 == .latest(libraryId: "v2")
            }
        }
        t.test("regression: loose videos are frames, never cropped to a poster") {
            t.expectEqual(shape(.latest(libraryId: "v1")), .frames)
            t.expectEqual(shape(.latest(libraryId: "v2")), .frames)
        }
        t.test("a shelf of videos does not take the shows' turn") {
            t.expectEqual(shape(.latest(libraryId: "shows")), .contact)
            t.expectEqual(shape(.forgotten), .poster)
        }
        t.test("switched off, every shelf is posters; Continue Watching keeps its stills") {
            t.expect(page.allSatisfy { shape($0, varied: false) == .poster })
            t.expectEqual(shape(.continueWatching), .poster)
        }
        t.test("a frame keeps the room's rules: held back, no stills where they are turned off, its own menu") {
            let card = source("Sources/Lumiere/Design/ContactCard.swift")
            t.expectEqual(card.components(separatedBy: ".coverHeldBack(").count, 3)
            t.expectEqual(card.components(separatedBy: "MetadataContextMenu(actions:").count, 3)
            t.expect(card.contains("RoomLook.showsTitle("))
            t.expect(source("Sources/Lumiere/Home/ShapedShelf.swift").contains("discreetArtLibraryIds.contains(library)"))
            t.expect(source("Sources/Lumiere/Home/HomeModel+Shapes.swift").contains("guard inRoom else"))
        }
    }
}
