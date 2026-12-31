import Foundation
import TestKit
import LumiereKit
import GRDB

/// The detail page redraws from the database, not from whoever remembered to
/// tell it. These pin the signal it listens to.
@MainActor
func registerWatchObservationTests(_ t: TestRunner) async {
    func fixture() async throws -> (LibraryRepository, LibraryDatabase) {
        let database = try LibraryDatabase(inMemory: true)
        let session = JellyfinSession(
            serverURL: URL(string: "http://demo.local")!, serverName: "Test",
            serverId: "s1", userId: "u1", userName: "test", deviceId: "d1"
        )
        try await database.writer.write { db in
            for (id, type, series) in [("show", "Series", nil), ("e1", "Episode", "show"),
                                       ("other", "Episode", "elsewhere")] as [(String, String, String?)] {
                try db.execute(sql: """
                    INSERT INTO item (id, serverId, type, name, sortName, seriesId, parentId, syncedAt)
                    VALUES (?, 's1', ?, ?, ?, ?, ?, ?)
                    """, arguments: [id, type, id, id, series, series, Date()])
            }
        }
        return (LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t")), database)
    }
    func save(_ id: String, at ticks: Int64, _ database: LibraryDatabase) async throws {
        try await database.writer.write { db in
            var row = UserDataRecord(itemId: id, from: nil, updatedAt: Date())
            row.playbackPositionTicks = ticks
            try row.save(db)
        }
    }

    await t.suite("Watch-state observation") { t in
        await t.test("a change under the show is seen; one elsewhere, or none at all, is not") {
            let (repository, database) = try await fixture()
            let seen = Tally()
            let watch = Task { for await _ in await repository.watchStateChanges(under: "show") { await seen.add() } }
            try await Task.sleep(for: .milliseconds(200))
            t.expectEqual(await seen.count, 0, "the state a page opens with is not a change to it")
            try await save("other", at: 1, database)
            try await Task.sleep(for: .milliseconds(200))
            t.expectEqual(await seen.count, 0, "another show's episode")
            try await save("e1", at: 1, database)
            try await seen.reaches(1)
            t.expectEqual(await seen.count, 1)
            watch.cancel()
        }

        // regression: behind a two-hour film every saved position was kept, and on
        // closing it the page re-read itself once for each: the "refreshes several
        // times a second" of 2026-12-26, and a busy main thread for minutes.
        await t.test("regression: a film's saved places are one redraw when it closes, not hundreds") {
            let (repository, database) = try await fixture()
            let seen = Tally()
            let film = PlaybackActivity()
            film.begin()
            let watch = Task {
                for await _ in await repository.watchStateChanges(under: "show") {
                    await seen.add()
                    await film.untilIdle()
                }
            }
            // Until the watch has begun a write is part of the state it starts from.
            var place: Int64 = 1
            while await seen.count == 0, place < 200 {
                try await save("e1", at: place, database)
                place += 1
                try await Task.sleep(for: .milliseconds(10))
            }
            for step in 0..<120 { try await save("e1", at: place + Int64(step), database) }
            try await Task.sleep(for: .milliseconds(300))
            film.end()
            try await Task.sleep(for: .milliseconds(300))
            let count = await seen.count
            t.expect(count <= 3, "the page would have re-read itself \(count) times")
            watch.cancel()
        }
    }
}

private actor Tally {
    private(set) var count = 0
    func add() { count += 1 }
    /// Waits up to two seconds for `target`.
    func reaches(_ target: Int) async throws {
        for _ in 0..<100 where count < target { try await Task.sleep(for: .milliseconds(20)) }
    }
}
