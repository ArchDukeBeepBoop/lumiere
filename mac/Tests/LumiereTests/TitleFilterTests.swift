import Foundation
import GRDB
import LumiereKit
import TestKit

/// The library filter bar, and the orders that rank by what is trending,
/// popular or best rated (2026-12-24).
@MainActor
func registerTitleFilterTests(_ t: TestRunner) async {
    func facts(_ json: String) throws -> TitleFacts { try JSONDecoder().decode(TitleFacts.self, from: Data(json.utf8)) }

    /// Four films: a and b anime of winter 2024, c airing, d nothing is known of.
    func library() async throws -> (LibraryRepository, LibraryDatabase) {
        let (repository, database) = try makeRepository()
        try insert(database, id: "a", name: "A", genres: ["Comedy", "Romance"], year: 2024, played: true)
        try insert(database, id: "b", name: "B", genres: ["Comedy"], year: 2024)
        try insert(database, id: "c", name: "C", genres: ["Drama"], year: 2023, favourite: true)
        try insert(database, id: "d", name: "D", year: 2022)
        try await database.writer.write { db in
            try db.execute(sql: """
                UPDATE item SET releaseDate = '2024-01-09', communityRating = 8.4, studios = 'Bones' WHERE id = 'a';
                UPDATE item SET releaseDate = '2024-07-02', communityRating = 7.1, studios = 'MAPPA' WHERE id = 'b';
                UPDATE item SET communityRating = 9.0, runTimeTicks = 78000000000 WHERE id = 'c';
                """)
        }
        try await repository.saveFacts(facts("""
            {"tags":["Time Travel","School"],"items":{
              "a":{"f":"TV","s":"finished","l":"ja","q":"1080p","h":true,"a":["ja","en"],"u":["en"],"t":[0,1],"tr":10,"mo":900,"ye":20,"al":500,"be":840},
              "b":{"f":"OVA","s":"airing","l":"ja","a":["ja"],"t":[1],"tr":950,"mo":30,"ye":700,"al":100,"be":600},
              "c":{"f":"Film","s":"finished","l":"en","q":"4K","a":["en"],"tr":300,"mo":400,"ye":300,"al":900,"be":890}}}
            """), tag: "one")
        return (repository, database)
    }
    func ids(_ repository: LibraryRepository, _ filter: TitleFilter,
             sort: LibraryRepository.Sort = .title) async throws -> [String] {
        try await repository.entries(sort: sort, libraryId: "lib", limit: 50, filter: filter).map(\.id)
    }
    func filter(_ change: (inout TitleFilter) -> Void) -> TitleFilter { var f = TitleFilter(); change(&f); return f }

    await t.suite("The filter bar") { t in
        await t.test("each field narrows, and the count and the rail agree with the grid") {
            let (repository, _) = try await library()
            let cases: [(TitleFilter, [String])] = [
                (filter { $0[.genre] = ["Comedy"] }, ["a", "b"]),
                (filter { $0[.tag] = ["School"] }, ["a", "b"]),
                (filter { $0[.studio] = ["Bones"] }, ["a"]),
                (filter { $0[.year] = ["2024"] }, ["a", "b"]),
                (filter { $0[.year] = ["2024"]; $0[.season] = ["1"] }, ["a"]),
                (filter { $0[.format] = ["OVA"] }, ["b"]),
                (filter { $0[.status] = ["finished"] }, ["a", "c"]),
                (filter { $0[.language] = ["ja"] }, ["a", "b"]),
                (filter { $0[.audio] = ["en"] }, ["a", "c"]),
                (filter { $0[.subtitles] = ["en"] }, ["a"]),
                (filter { $0[.quality] = ["HDR"] }, ["a"]),
                (filter { $0.minimumRating = 8 }, ["a", "c"]),
                (filter { $0.length = .epic }, ["c"]),
                (filter { $0.favouritesOnly = true }, ["c"]),
                (filter { $0.watch = .watched }, ["a"]),
                (filter { $0.watch = .unwatched }, ["b", "c", "d"]),
            ]
            for (each, wanted) in cases {
                t.expectEqual(try await ids(repository, each), wanted)
                t.expectEqual(try await repository.count(libraryId: "lib", filter: each), wanted.count)
                let rail = try await repository.alphabetAnchors(libraryId: "lib", types: [.movie], sort: .title, filter: each)
                t.expectEqual(rail.map(\.id), wanted)
            }
        }
        await t.test("what is not all there is found, by the show for an episode") {
            let (repository, database) = try await library()
            t.expectEqual(try await ids(repository, filter { $0.incompleteOnly = true }), [])
            try insert(database, id: "s", name: "S", year: 2020)
            try insert(database, id: "whole", name: "W", year: 2020)
            try insert(database, id: "e", name: "E", year: 2020)
            try await database.writer.write { db in
                try db.execute(sql: """
                    UPDATE item SET missing = 'cut' WHERE id IN ('d', 'e');
                    UPDATE item SET missing = '' WHERE id = 'c';
                    UPDATE item SET type = 'Series' WHERE id IN ('s', 'whole');
                    UPDATE item SET type = 'Episode', seriesId = 's', libraryId = NULL WHERE id = 'e';
                    """)
            }
            let broken = filter { $0.incompleteOnly = true }
            t.expectEqual(try await ids(repository, broken), ["d", "s"])
            t.expectEqual(broken.count, 1)
            t.expect(!broken.isEmpty)
        }
        await t.test("two genres mean both, two years mean either") {
            let (repository, _) = try await library()
            t.expectEqual(try await ids(repository, filter { $0[.genre] = ["Comedy", "Romance"] }), ["a"])
            t.expectEqual(try await ids(repository, filter { $0[.year] = ["2024", "2023"] }), ["a", "b", "c"])
        }
        await t.test("every order ranks by its own figure, and what is unknown comes last") {
            let (repository, _) = try await library()
            t.expectEqual(try await ids(repository, .none, sort: .trending), ["b", "c", "a", "d"])
            t.expectEqual(try await ids(repository, .none, sort: .popularMonth), ["a", "c", "b", "d"])
            t.expectEqual(try await ids(repository, .none, sort: .popularYear), ["b", "c", "a", "d"])
            t.expectEqual(try await ids(repository, .none, sort: .popular), ["c", "a", "b", "d"])
            t.expectEqual(try await ids(repository, .none, sort: .best), ["c", "a", "b", "d"])
            let turned = try await repository.entries(sort: .popular, descending: false, libraryId: "lib", limit: 50).map(\.id)
            t.expectEqual(turned, ["b", "a", "c", "d"])
        }
        await t.test("the bar offers what the library holds, most first, and nothing private") {
            let (repository, _) = try await library()
            let choices = try await repository.filterChoices(libraryId: "lib", types: [.movie])
            t.expectEqual(choices[.tag]?.map(\.name), ["School", "Time Travel"])
            t.expectEqual(choices[.tag]?.map(\.count), [2, 1])
            t.expectEqual(choices[.year]?.map(\.name), ["2024", "2023", "2022"])
            t.expectEqual(choices[.season]?.map(\.name), ["1", "3"])
            t.expectEqual(choices[.studio]?.count, 2)
            await repository.setScope(privateIds: ["lib"], roomIds: [])
            let elsewhere = try await repository.entries(sort: .trending, limit: 50, filter: filter { $0[.tag] = ["School"] })
            t.expectEqual(elsewhere.map(\.id), [])
        }
        await t.test("a new version replaces the old whole, and one that never came leaves it") {
            let (repository, _) = try await library()
            do { try await repository.refreshFacts(); t.expect(false, "no server answers here") } catch {}
            t.expectEqual(try await ids(repository, filter { $0[.tag] = ["School"] }), ["a", "b"])
            try await repository.saveFacts(facts(#"{"tags":["School"],"items":{"d":{"t":[0]}}}"#), tag: "two")
            t.expectEqual(try await ids(repository, filter { $0[.tag] = ["School"] }), ["d"])
            t.expect(try await repository.hasStandings() == false)
        }
        t.test("one season of one year heads the page, and chips say what they are") {
            t.expectEqual(filter { $0[.year] = ["2024"]; $0[.season] = ["1"] }.heading, "Winter 2024")
            t.expectNil(filter { $0[.season] = ["1"] }.heading)
            let english = Locale(identifier: "en")
            t.expectEqual(TitleFilter.label("ja", in: .language, locale: english), "Japanese")
            t.expectEqual(TitleFilter.label("airing", in: .status), "Airing now")
        }
        t.test("a library opens in the order it was left") {
            let defaults = scratchDefaults()
            t.expectEqual(LibrarySortMemory.read("x", from: defaults).sort, .title)
            LibrarySortMemory.write("x", sort: .trending, descending: false, to: defaults)
            t.expectEqual(LibrarySortMemory.read("x", from: defaults).sort, .trending)
            t.expectEqual(LibrarySortMemory.read("x", from: defaults).descending, false)
            t.expectEqual(LibrarySortMemory.read("y", from: defaults).sort, .title)
        }
        // regression: the first launch of 1.5 asked while the server was still
        // starting, and the bar had no tags or rankings for half an hour.
        t.test("regression: an unanswered request for the bar's data is asked again soon") {
            let path = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
                .deletingLastPathComponent().appendingPathComponent("Sources/Lumiere/AppModel+Facts.swift")
            let text = (try? String(contentsOf: path, encoding: .utf8)) ?? ""
            t.expect(text.contains("var wait = Self.factsRetry") && text.contains("Task.sleep(for: wait)"))
        }
        t.test("the app asks for the server that keeps standings") {
            t.expect(ServerCompatibility.requiredLevel >= 23)
        }
    }

    await t.suite("The private room's collections") { t in
        // regression: they were only inside the private library, the room's
        // Home having no shelf for them (2026-12-24).
        await t.test("regression: Home has them with the room open and not otherwise") {
            let (repository, database) = try makeRepository()
            try insert(database, id: "set", name: "Set")
            try insert(database, id: "film", name: "Film")
            try await database.writer.write { try $0.execute(sql: "UPDATE item SET type = 'BoxSet' WHERE id = 'set'") }
            await repository.setScope(privateIds: ["lib"], roomIds: [])
            t.expectEqual(try await repository.roomCollections().map(\.id), [])
            await repository.setScope(privateIds: [], roomIds: ["lib"])
            t.expectEqual(try await repository.roomCollections().map(\.id), ["set"])
        }
        t.test("the shelf is second on Home, so the shelf limit never drops it") {
            let order = HomeOrder.defaultOrder(libraryIds: []).filter(\.isShelf)
            t.expectEqual(order[1], .roomCollections)
            let kept = HomeOrder.resolve(stored: "spotlight,topAnime,continueWatching,nextUp", libraryIds: [])
            t.expectEqual(kept[(kept.firstIndex(of: .continueWatching) ?? 0) + 1], .roomCollections)
        }
    }
}
