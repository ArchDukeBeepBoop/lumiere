import Foundation
import GRDB
import os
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
        // regression: 27,000 rows were read to find Anime's 875 shows, at every
        // shelf, card and count, and all 56,000 for the list of genres.
        await t.test("regression: a library's titles are found without reading its episodes") {
            guard let database = try? LibraryDatabase(inMemory: true) else { t.expect(false); return }
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x",
                                          serverId: "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let titles = LibraryRepository.topLevelTypes
            let asked: [(String, String, () async throws -> Void)] = [
                ("a library's count", "(libraryId=? AND type=?", { _ = try await repository.count(types: titles, libraryId: "a") }),
                ("a library's shelf", "(libraryId=? AND type=?", {
                    _ = try await repository.entries(types: [.movie, .series, .video], sort: .latestContent, libraryId: "a", limit: 24)
                }),
                ("the best rated", "(libraryId=? AND type=?", {
                    _ = try await repository.entries(types: titles, sort: .rating, libraryId: "a", limit: 8)
                }),
                ("every library's newest", "(type=?", {
                    _ = try await repository.entries(types: [.movie, .series, .video], sort: .latestContent, limit: 24)
                }),
                ("the genres", "(type=?", { _ = try await repository.genreTallies(types: titles) }),
            ]
            for (name, wanted, ask) in asked {
                let plan = await plans(database, ask)
                t.expect(plan.contains(wanted), "\(name): \(plan)")
            }
        }
        await t.test("regression: shows the change feed misplaced in Latest are put right, once") {
            let folder = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
            defer { try? FileManager.default.removeItem(at: folder) }
            try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
            let url = folder.appendingPathComponent("library.db")
            // A cache from before: the show carries its own date, not its episode's.
            let old = try LibraryDatabase(url: url)
            try await old.writer.write { db in
                for (id, type, series, added) in [("show", "Series", nil, "2020-01-01 00:00:00.000"),
                                                  ("new", "Episode", "show", "2026-12-20 00:00:00.000")] as [(String, String, String?, String)] {
                    try db.execute(sql: """
                        INSERT INTO item (id, serverId, type, name, sortName, isFolder, syncedAt, seriesId, dateCreated, contentDate)
                        VALUES (?, 's', ?, ?, ?, 0, '2026-12-20 00:00:00.000', ?, ?, ?)
                        """, arguments: [id, type, id, id, series, added, added])
                }
                try db.execute(sql: "DELETE FROM grdb_migrations WHERE identifier = 'v35_item_library_type'")
            }
            try old.writer.close()
            let new = try LibraryDatabase(url: url)
            let date = try await new.writer.read { try String.fetchOne($0, sql: "SELECT contentDate FROM item WHERE id = 'show'") }
            t.expectEqual(date, "2026-12-20 00:00:00.000")
        }
        t.test("regression: a repair that renames titles does not read the whole library again") {
            // Two gigabytes of writes at 00:58 on 2026-12-27, for names the change feed brings.
            let fixes = source("Sources/Lumiere/Settings/Health/HealthDesk+Mending.swift")
            for line in fixes.components(separatedBy: "\n") where line.contains("startSync(full: true") {
                t.expect(line.contains("if !app.hasChangeFeed {"), line)
            }
        }
        t.test("regression: a rebuild reads its shelves side by side, not one after another") {
            let rebuild = source("Sources/Lumiere/Home/HomeModel+Rebuild.swift")
            for read in ["async let resumeRead", "async let finishRead", "async let forgottenRead", "async let shelvesRead",
                         "async let latestRead", "async let cards", "async let spotlightRead", "async let genresRead",
                         "async let topRead", "async let roomRead"] {
                t.expect(rebuild.contains(read), "\(read) — read in turn, the rebuild was the sum of them all")
            }
            for file in ["Libraries", "Spotlight", "Latest"] {
                t.expect(source("Sources/Lumiere/Home/HomeModel+\(file).swift").contains(".sideBySide {"),
                         "\(file): eleven libraries in turn")
            }
            t.expect(source("Sources/Lumiere/Home/HomeModel+Top10.swift").contains("async let films"))
        }
        t.test("regression: no slow answer from the server holds a rebuild") {
            // Pinned collections are asked of the server, and were awaited between
            // the cards and the rest: 19.7 s on 2026-12-27, 54.7 s at worst.
            let rebuild = source("Sources/Lumiere/Home/HomeModel+Rebuild.swift")
            for row in ["PinnedCollectionRows.shared", "ContinueFranchise.shared", "loadBecauseYouWatched("] {
                let lines = rebuild.components(separatedBy: "\n").filter { $0.contains(row) }
                t.expect(!lines.isEmpty && lines.allSatisfy { $0.contains("Task {") }, "\(row) is waited for")
            }
            t.expect(!source("Sources/Lumiere/Home/HomeModel+Libraries.swift").contains("PinnedCollectionRows"))
            t.expect(!rebuild.contains("await nextUpTask.value\n        guard"), "Next Up must never hold the rebuild")
        }
        t.test("regression: a rebuild that found the same titles redraws nothing") {
            // Every row was written again after each change on the server, and
            // writing one redraws it whatever it holds.
            let rows = "resume|leftAWhile|finishSeason|forgotten|libraryShelves|recentlyAdded|spotlight|spotlightReasons"
                + "|genreCards|topFilms|topSeries|topAnime|libraryCards|nextUp|wallEntries"
            let folder = root.appendingPathComponent("Sources/Lumiere/Home")
            let files = ((try? FileManager.default.contentsOfDirectory(atPath: folder.path)) ?? [])
                .filter { $0.hasPrefix("HomeModel+") && $0 != "HomeModel+Show.swift" }
            t.expect(files.count > 10)
            for file in files {
                for line in source("Sources/Lumiere/Home/\(file)").components(separatedBy: "\n")
                where line.range(of: "^ +(\(rows)) = [^\\[]", options: .regularExpression) != nil {
                    t.expect(false, "\(file): \(line.trimmingCharacters(in: .whitespaces)) — use show(…)")
                }
            }
            let view = source("Sources/Lumiere/Home/HomeView.swift")
            t.expect(view.contains("model.recentlyAdded.isEmpty && model.isLoading"),
                     "read first, isLoading redraws the page at the start and end of every rebuild")
        }
        await t.test("answers asked for side by side come back in order, and none waits for another") {
            // Each waits until all have been asked: in turn, none would answer.
            let gate = Gate(4)
            let answers = await Timeout.run(seconds: 5) {
                await [3, 1, 2, 0].sideBySide { number in await gate.arrive(); return number * 10 }
            }
            t.expect(answers == [30, 10, 20, 0], "\(String(describing: answers))")
            t.expect(await [Int]().sideBySide { $0 }.isEmpty)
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

/// Lets nobody through until everyone has arrived.
private actor Gate {
    private var missing: Int
    private var waiting: [CheckedContinuation<Void, Never>] = []
    init(_ count: Int) { missing = count }
    func arrive() async {
        missing -= 1
        guard missing > 0 else { waiting.forEach { $0.resume() }; return }
        await withCheckedContinuation { waiting.append($0) }
    }
}

/// How SQLite answers what `ask` asks for.
@MainActor
private func plans(_ database: LibraryDatabase, _ ask: () async throws -> Void) async -> String {
    let heard = OSAllocatedUnfairLock(initialState: [String]())
    try? await database.writer.write { db in
        db.trace { event in
            let sql = "\(event)"
            if sql.hasPrefix("SELECT") { heard.withLock { $0.append(sql) } }
        }
    }
    try? await ask()
    let asked = heard.withLock { $0 }
    let plans = try? await database.writer.write { db in
        db.trace(nil)
        return try asked.flatMap { sql in
            try Row.fetchAll(db, sql: "EXPLAIN QUERY PLAN " + sql.replacingOccurrences(of: "?", with: "'x'"))
                .map { ($0["detail"] as String?) ?? "" }
        }.joined(separator: " | ")
    }
    return plans ?? "no plan"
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
