import Foundation
import GRDB
import LumiereKit
import TestKit

/// Favourites as a page worth coming back to (2026-12-21).
@MainActor
func registerFavouriteShelvesTests(_ t: TestRunner) async {
    let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func row(_ id: String, _ type: String, series: String? = nil, favourite: Bool = false,
             played: Date? = nil, unplayed: Int? = nil) throws -> (ItemRecord, UserDataRecord) {
        var json: [String: Any] = ["Id": id, "Name": id, "Type": type, "IsFolder": type == "Series"]
        if let series { json["SeriesId"] = series; json["SeriesName"] = series }
        let item = ItemRecord(from: try JellyfinClient.decoder.decode(
            JellyfinItem.self, from: JSONSerialization.data(withJSONObject: json)), serverId: "s1", syncedAt: Date())
        var data = UserDataRecord(itemId: id, from: nil, updatedAt: Date())
        data.isFavorite = favourite
        data.lastPlayedDate = played
        data.unplayedItemCount = unplayed
        return (item, data)
    }

    await t.suite("Favourites shelves") { t in
        // regression: Favourites was one A–Z wall, the same every visit, with
        // starred episodes squeezed into the poster grid.
        await t.test("regression: shows partway through lead, episodes get their shelf, the rest wait") {
            let session = JellyfinSession(serverURL: URL(string: "http://demo.local")!, serverName: "T",
                                          serverId: "s1", userId: "u1", userName: "t", deviceId: "d1")
            let database = try LibraryDatabase(inMemory: true)
            let repository = LibraryRepository(database: database, client: JellyfinClient(session: session, token: "t"))
            let rows = [
                try row("going", "Series", favourite: true, unplayed: 4),
                try row("going-e1", "Episode", series: "going", played: Date()),
                try row("fresh", "Series", favourite: true, unplayed: 12),
                try row("film", "Movie", favourite: true),
                try row("ep", "Episode", series: "other", favourite: true),
            ]
            try await database.writer.write { db in for (item, data) in rows { try item.save(db); try data.save(db) } }
            let shelves = try await repository.favouriteShelves(day: 1)
            t.expectEqual(shelves.keepGoing.map(\.id), ["going"])
            t.expectEqual(shelves.moments.map(\.id), ["ep"])
            t.expectEqual(Set(shelves.waiting.map(\.id)), ["fresh", "film"])
            let wall = try await repository.favouriteEntries(limit: 50, types: ["Series", "Movie", "BoxSet", "Folder"])
            t.expect(!wall.contains { $0.id == "ep" }, "an episode is not a poster on the wall")
        }
        t.test("the waiting order holds all day and turns the next") {
            let ids = (1...30).map { "t\($0)" }
            t.expectEqual(DailyOrder.shuffled(ids, day: 700), DailyOrder.shuffled(ids.reversed(), day: 700))
            t.expect(DailyOrder.shuffled(ids, day: 700) != DailyOrder.shuffled(ids, day: 701))
            t.expectEqual(Set(DailyOrder.shuffled(ids, day: 5)), Set(ids))
        }
        t.test("the wall uses the standard poster size, and the shelves open the page") {
            let view = source("Sources/Lumiere/Library/FavouritesView.swift")
            t.expect(view.contains("GridItem(.adaptive(minimum: Theme.Art.shelfPosterWidth)"))
            t.expect(!view.contains("minimum: 140, maximum: 180"))
            t.expect(view.contains("FavouritesShelvesView(") && view.contains("types: Self.wallTypes"))
        }
    }
}
