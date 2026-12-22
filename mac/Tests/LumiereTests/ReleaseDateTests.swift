import Foundation
import TestKit
import LumiereKit
import GRDB

/// What Release date sorts and groups by. See `ItemRecord.releaseDate`.
@MainActor
func registerReleaseDateTests(_ t: TestRunner) async {

    func makeRepository() throws -> (LibraryRepository, LibraryDatabase) {
        let database = try LibraryDatabase(inMemory: true)
        let session = JellyfinSession(serverURL: URL(string: "http://demo.local")!, serverName: "Test",
                                      serverId: "s1", userId: "u1", userName: "test", deviceId: "d1")
        return (LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t")), database)
    }

    func insert(_ database: LibraryDatabase, id: String, type: String, premiere: String? = nil,
                year: Int? = nil, seriesId: String? = nil) throws {
        var json: [String: Any] = ["Id": id, "Name": id, "Type": type]
        if let premiere { json["PremiereDate"] = premiere + "T04:00:00.0000000Z" }
        if let year { json["ProductionYear"] = year }
        if let seriesId { json["SeriesId"] = seriesId }
        var record = ItemRecord(from: try JellyfinClient.decoder.decode(JellyfinItem.self,
                                from: JSONSerialization.data(withJSONObject: json)), serverId: "s1", syncedAt: Date())
        record.libraryId = "lib"
        try database.writer.write { db in try record.save(db) }
    }

    func names(_ repository: LibraryRepository, descending: Bool) async throws -> [String] {
        try await repository.entries(types: [.series, .movie], sort: .releaseDate, descending: descending,
                                     libraryId: "lib", limit: 20, projection: .tile).map(\.item.name)
    }

    await t.suite("Release date") { t in
        // regression: a show with no premiere of its own — this season's anime — sorted as undated (2026-12-19).
        await t.test("regression: a show with no premiere dates from its first episode") {
            let (repository, database) = try makeRepository()
            try insert(database, id: "airing", type: "Series")
            try insert(database, id: "airing-e1", type: "Episode", premiere: "2026-10-04", seriesId: "airing")
            try insert(database, id: "airing-e2", type: "Episode", premiere: "2026-10-11", seriesId: "airing")
            try insert(database, id: "older", type: "Series", premiere: "2024-04-06")
            try await repository.refreshContentDates(libraryId: "lib")
            t.expectEqual(try await names(repository, descending: true), ["airing", "older"])
        }

        // regression: ascending put every undated title first (2026-12-19).
        await t.test("regression: no date at all is last either way; a year alone sorts by its year") {
            let (repository, database) = try makeRepository()
            try insert(database, id: "undated", type: "Movie")
            try insert(database, id: "y2010", type: "Movie", year: 2010)
            try insert(database, id: "d2005", type: "Movie", premiere: "2005-03-01")
            try insert(database, id: "d2020", type: "Movie", premiere: "2020-03-01")
            t.expectEqual(try await names(repository, descending: true), ["d2020", "y2010", "d2005", "undated"])
            t.expectEqual(try await names(repository, descending: false), ["d2005", "y2010", "d2020", "undated"])
        }

        // regression: the grid's narrowed rows left the date out, so every season heading read "unknown" (2026-12-19).
        await t.test("regression: the grid's rows carry the date the season headings read") {
            let (repository, database) = try makeRepository()
            try insert(database, id: "fall", type: "Series", premiere: "2026-10-04")
            try insert(database, id: "spring", type: "Series", premiere: "2026-04-05")
            try await repository.refreshContentDates(libraryId: "lib")
            let rows = try await repository.entries(types: [.series], sort: .releaseDate, descending: true,
                                                    libraryId: "lib", limit: 20, projection: .tile)
            let sections = AnimeSeasonSections.group(rows)
            t.expectEqual(sections.map(\.title), ["Fall 2026", "Spring 2026"])
        }

        t.test("browsing a show does not undo its worked-out date") {
            // Rows rebuilt from a payload carry it, as they carry contentDate.
            let derived = (try? String(contentsOfFile: #filePath.replacingOccurrences(
                of: "Tests/LumiereTests/ReleaseDateTests.swift",
                with: "Sources/LumiereKit/Library/ItemRecord+Derived.swift"), encoding: .utf8)) ?? ""
            t.expect(derived.contains("releaseDate = existing?.releaseDate"))
        }
    }
}
