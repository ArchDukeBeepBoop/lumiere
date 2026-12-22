import Foundation
import TestKit
import LumiereKit
import GRDB

/// Finding a title by the name of its file.
@MainActor
func registerSearchFileNameTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func record(_ json: [String: Any]) throws -> ItemRecord {
        let data = try JSONSerialization.data(withJSONObject: json)
        let item = try JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
        return ItemRecord(from: item, serverId: "s", syncedAt: Date())
    }
    // The real shape: the server matched the show and renamed every episode to
    // its official English title; only the file still says what it was called.
    let episode: [String: Any] = [
        "Id": "e1", "Name": "The Journey's End", "Type": "Episode",
        "SeriesName": "Frieren: Beyond Journey's End", "SeriesId": "s1",
        "Path": "/Volumes/Media/Anime/Sousou no Frieren/[SubsPlease] Sousou no Frieren - 01 (1080p) [ABCD1234].mkv",
    ]

    await t.suite("Search finds a title by its file name") { t in
        // regression: searching the name on disk found nothing once the server had
        // renamed a title — 4,487 episodes, 182 shows, 49 films (2026-12-15).
        t.test("regression: a renamed episode matches the words of its file name") {
            let key = try record(episode).searchKey
            t.expect(SearchKey.matches(term: "sousou no frieren", key: key), key)
            t.expect(SearchKey.matches(term: "subsplease frieren 01", key: key), key)
            t.expect(SearchKey.matches(term: "journey end", key: key), "the official name still matches")
        }
        t.test("a show matches its folder's name, and a folder's dot is not an extension") {
            t.expectEqual(SearchKey.fileStem("/tv/Mr. Robot"), "Mr. Robot")
            t.expectEqual(SearchKey.fileStem("/films/Hotaru no Haka (1988).mkv"), "Hotaru no Haka (1988)")
            t.expectEqual(SearchKey.fileStem(#"D:\Films\Totoro.m2ts"#), "Totoro")
            let show = try record(["Id": "s1", "Name": "Grave of the Fireflies", "Type": "Movie",
                                   "Path": "/films/Hotaru no Haka (1988).mkv"])
            t.expect(SearchKey.matches(term: "hotaru haka", key: show.searchKey), show.searchKey)
        }
        t.test("a file named like its title adds nothing to the key") {
            let film = try record(["Id": "m", "Name": "Arrival", "Type": "Movie", "Path": "/films/Arrival.mkv"])
            t.expectEqual(film.searchKey, "arrival")
        }
        await t.test("the library search returns it") {
            let database = try LibraryDatabase(inMemory: true)
            let session = JellyfinSession(serverURL: URL(string: "http://127.0.0.1:9")!, serverName: "x",
                                          serverId: "s", userId: "u", userName: "u", deviceId: "d")
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let row = try record(episode)
            try await database.writer.write { db in try row.save(db) }
            let found = try await repository.entries(types: [.episode], sort: .title, limit: 10,
                                                     searchTerm: "Sousou no Frieren")
            t.expectEqual(found.map(\.id), ["e1"])
        }
        t.test("titles already cached are re-keyed, not left for a resync") {
            let migrations = (try? String(contentsOf: root.appendingPathComponent(
                "Sources/LumiereKit/Library/LibraryDatabase+Migrations4.swift"), encoding: .utf8)) ?? ""
            t.expect(migrations.contains(#"registerMigration("v32_item_search_file_name")"#))
            t.expect(migrations.contains("alternative: row[\"originalTitle\"], path: row[\"path\"]"))
        }
    }
}
