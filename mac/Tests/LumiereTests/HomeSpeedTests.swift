import Foundation
import GRDB
import TestKit
import LumiereKit

@MainActor
func registerHomeSpeedTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    await t.suite("Home speed") { t in
        // regression: watch history was sorted whole — ~26,000 rows for 120 —
        // twice a rebuild, 0.18 s each on the real cache.
        await t.test("regression: watch history is read newest first from an index, never sorted whole") {
            guard let database = try? LibraryDatabase(inMemory: true) else { t.expect(false); return }
            let details = (try? await database.writer.read { db in
                try Row.fetchAll(db, sql: """
                    EXPLAIN QUERY PLAN SELECT item.id FROM item JOIN userData u ON u.itemId = item.id
                    WHERE u.played = 1 AND u.lastPlayedDate IS NOT NULL
                    ORDER BY u.lastPlayedDate DESC LIMIT 120
                    """).map { ($0["detail"] as String?) ?? "" }.joined(separator: " | ")
            }) ?? ""
            t.expect(details.contains("userData_on_played_recent"), "plan: \(details)")
            t.expect(!details.contains("TEMP B-TREE"), "a sort of the whole history is back: \(details)")
        }
        t.test("regression: a rebuild reads its shelves side by side, not one after another") {
            let rebuild = source("Sources/Lumiere/Home/HomeModel+Rebuild.swift")
            for read in ["async let resumeRead", "async let finishRead", "async let forgottenRead", "async let shelvesRead",
                         "async let cards", "async let spotlightRead", "async let genresRead", "async let topRead"] {
                t.expect(rebuild.contains(read), "\(read) — read in turn, the rebuild was the sum of them all")
            }
            t.expect(!rebuild.contains("await nextUpTask.value\n        guard"), "Next Up must never hold the rebuild")
        }
        t.test("regression: Home off screen is not rebuilt; coming back rebuilds once, by a load that always reads") {
            let refresh = source("Sources/Lumiere/Home/HomeModel+Coalescing.swift")
            t.expect(refresh.contains("guard isOnScreen else {") && refresh.contains("missedRefresh = reason"),
                     "every new file rebuilt a Home nobody was looking at")
            let view = source("Sources/Lumiere/Home/HomeView.swift")
            t.expect(view.contains(".onDisappear { model?.isOnScreen = false }"))
            t.expect(view.contains("model.isOnScreen = true"))
            t.expect(view.contains(#"reason: missed == nil ? "home appeared" : "after changes while away")"#),
                     "a missed change must rebuild with a named reason, never one that can be skipped as identical")
        }
        t.test("regression: a reload during a rebuild queues once, with its own libraries") {
            let model = source("Sources/Lumiere/Home/HomeModel.swift")
            t.expect(model.contains("pendingReload = (libraries, layout, reason)"),
                     "bursts restarted the rebuild each time; and a room change must not rebuild the old room")
            t.expect(model.contains("load(libraries: pending.libraries, layout: pending.layout, reason: pending.reason)"))
            t.expect(model.contains("await rebuild(libraries: libraries, layout: layout, hidden: hidden, generation: generation)"))
        }
    }
}

@MainActor
func registerLibraryCardTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Library cards") { t in
        // regression: a portrait card with one poster looked like a film or a
        // show in a row of them (the Director, 2026-12-06).
        t.test("regression: a library card is a wide fanned stack, never a single poster") {
            let card = source("Sources/Lumiere/Home/LibraryCard.swift")
            t.expect(card.contains("found.count < 3"), "up to three posters in the pile")
            t.expect(card.contains("Theme.Art.libraryStackWidth") && card.contains("Theme.Art.libraryStackHeight"))
            t.expect(card.contains(".rotationEffect("), "the back posters lean")
            t.expect(card.contains("Theme.Art.libraryStackOverhang"),
                     "regression: the pile's frame makes room for the lean, or the card's edge clips a poster")
            t.expect(!card.contains("width / Theme.Art.posterAspect"), "the card itself is no longer poster-shaped")
            t.expect(!card.contains(".shadow(color: Theme.Palette.cardShadow, radius: 4"),
                     "no shadow per poster: an offscreen buffer each, eleven cards over")
            let shelf = source("Sources/Lumiere/Home/LibraryShelf.swift")
            t.expect(shelf.contains("itemWidth: Theme.Art.libraryStackWidth"), "the row is laid out for the wide card")
        }
    }
}
