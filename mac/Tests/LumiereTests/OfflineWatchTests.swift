import Foundation
import TestKit
import LumiereKit
import GRDB

private func repository(_ url: URL) throws -> (LibraryRepository, LibraryDatabase, JellyfinClient) {
    let database = try LibraryDatabase(inMemory: true)
    let session = JellyfinSession(serverURL: url, serverName: "T", serverId: "s", userId: "u", userName: "u", deviceId: "d")
    let client = JellyfinClient(session: session, token: "t")
    return (LibraryRepository(database: database, client: client), database, client)
}

/// Nothing listens there: the server is away.
private let away = URL(string: "http://127.0.0.1:1")!

/// A season with two episodes, the first of them watched.
private func seedSeason(_ database: LibraryDatabase) async throws {
    try await database.writer.write { db in
        for (id, type, parent) in [("season", "Season", nil), ("e1", "Episode", "season"), ("e2", "Episode", "season")]
            as [(String, String, String?)] {
            try db.execute(sql: """
                INSERT INTO item (id, serverId, type, name, sortName, searchKey, isFolder, syncedAt, libraryId, parentId, seasonId)
                VALUES (?, 's', ?, ?, ?, ?, ?, ?, 'tv', ?, ?)
                """, arguments: [id, type, id, id, id, type == "Season", Date(), parent, parent])
            var state = UserDataRecord(itemId: id, from: nil, updatedAt: Date())
            state.played = id == "e1"
            try state.save(db)
        }
    }
}

/// What was watched with the server away reaches it once, whole and in the right order.
@MainActor
func registerOfflineWatchTests(_ t: TestRunner) async {
    await t.suite("Watched offline") { t in

        await t.test("regression: a place from before the server's newer one is dropped") {
            let (repository, _, _) = try repository(away)
            try await repository.enqueuePlayback(itemId: "e", positionSeconds: 900, played: false, mediaSourceId: nil)
            // The film played on, and a later report arrived.
            try await repository.clearPendingPlayback(itemId: "e", recordedBy: Date())
            t.expectEqual(try await repository.pendingPlaybackCount(), 0)
        }

        await t.test("a place recorded after that report stays") {
            let (repository, _, _) = try repository(away)
            let reported = Date(timeIntervalSinceNow: -5)
            try await repository.enqueuePlayback(itemId: "e", positionSeconds: 900, played: false, mediaSourceId: nil)
            try await repository.clearPendingPlayback(itemId: "e", recordedBy: reported)
            t.expectEqual(try await repository.pendingPlaybackCount(), 1)
        }

        await t.test("regression: a tick replaces older places and ticks for the season and under it") {
            let (repository, database, _) = try repository(away)
            try await seedSeason(database)
            try await repository.enqueuePlayback(itemId: "e2", positionSeconds: 300, played: false, mediaSourceId: nil)
            await repository.enqueueWrite(itemId: "e1", kind: .played, value: false)
            await repository.enqueueWrite(itemId: "e1", kind: .favorite, value: true)
            _ = await repository.setPlayed(itemId: "season", played: true)
            t.expectEqual(try await repository.pendingPlaybackCount(), 0)
            let waiting = await repository.pendingWrites().map { "\($0.itemId) \($0.kind.rawValue) \($0.value)" }.sorted()
            t.expectEqual(waiting, ["e1 favorite true", "season played true"])
        }

        await t.test("regression: a tick the server took drops the older one still waiting") {
            let server = RefusingServer(status: "200 OK", body: "{}")
            let (repository, database, _) = try repository(server.url)
            try await seedSeason(database)
            await repository.enqueueWrite(itemId: "e1", kind: .played, value: false)
            await repository.enqueueWrite(itemId: "e1", kind: .favorite, value: false)
            _ = await repository.setPlayed(itemId: "e1", played: true)
            _ = await repository.setFavorite(itemId: "e1", favorite: true)
            t.expectEqual(await repository.pendingWrites().count, 0)
        }

        await t.test("regression: undoing a season offline sends each episode as it was, not the season's tick") {
            let (repository, database, _) = try repository(away)
            try await seedSeason(database)
            let before = try await repository.watchSnapshot(of: "season")
            _ = await repository.setPlayed(itemId: "season", played: true)
            t.expect(await repository.restore(before), "kept for later is not a failure")
            let waiting = await repository.pendingWrites().map { "\($0.itemId) \($0.value)" }.sorted()
            t.expectEqual(waiting, ["e1 true", "e2 false"])
            t.expectEqual(try await repository.entry(id: "e2")?.isPlayed, false)
        }

        t.test("regression: only an answer that will never change drops what was waiting") {
            for status in [400, 404, 410] {
                t.expect(ConnectionState.isRefusedForGood(JellyfinError.httpError(status: status, body: nil)), "\(status)")
            }
            for status in [403, 408, 429, 500, 503] {
                t.expect(!ConnectionState.isRefusedForGood(JellyfinError.httpError(status: status, body: nil)), "\(status)")
            }
            t.expect(!ConnectionState.isRefusedForGood(JellyfinError.unauthorized))
            t.expect(!ConnectionState.isRefusedForGood(JellyfinError.notReachable(underlying: "")))
        }

        await t.test("regression: a request this app ended is not a server that is away") {
            let server = ScriptedServer { _ in Thread.sleep(forTimeInterval: 1); return .init(body: "{}") }
            let (_, _, client) = try repository(server.url)
            let asked = Task { try await client.markPlayed(itemId: "e", played: true) }
            try await Task.sleep(for: .milliseconds(200))
            asked.cancel()
            do {
                try await asked.value
                t.expect(false, "it was ended")
            } catch {
                t.expect(error is CancellationError, "\(error)")
                t.expect(!ConnectionState.isUnreachable(error))
                t.expect(ConnectionState.mayNotHaveArrived(error))
            }
        }

        await t.test("regression: a position that is no number is left out, not a crash") {
            for broken in [Double.nan, .infinity, -.infinity, 1e300] { t.expectNil(Ticks.from(seconds: broken)) }
            t.expectEqual(Ticks.from(seconds: -3), 0)
            t.expectEqual(Ticks.from(seconds: 1.5), 15_000_000)
            let (repository, database, _) = try repository(away)
            try await seedSeason(database)
            try await repository.enqueuePlayback(itemId: "e1", positionSeconds: .nan, played: false, mediaSourceId: nil)
            try await repository.applyLocalProgress(itemId: "e2", positionSeconds: .nan)
            t.expectEqual(try await repository.pendingPlaybackCount(), 0)
            t.expectEqual(try await repository.entry(id: "e2")?.userData?.playbackPositionTicks, 0)
        }
    }
}
