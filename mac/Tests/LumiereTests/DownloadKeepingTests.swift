import Foundation
import LumiereKit
import TestKit

/// Shows kept ready, trips and making room.
@MainActor
func registerDownloadKeepingTests(_ t: TestRunner) {
    func item(_ id: String, _ number: Int, season: Int = 1, played: Bool = false, at minutes: Int = 0, type: String = "Episode",
              show: String = "show") throws -> JellyfinItem {
        var object: [String: Any] = [
            "Id": id, "Name": id, "Type": type, "RunTimeTicks": 30 * 600_000_000,
            "UserData": ["Played": played, "PlaybackPositionTicks": minutes * 600_000_000, "PlayCount": played ? 1 : 0,
                         "IsFavorite": false] as [String: Any],
        ]
        if type == "Episode" { object.merge(["SeriesId": show, "SeriesName": show, "ParentIndexNumber": season, "IndexNumber": number]) { $1 } }
        return try JellyfinClient.decoder.decode(JellyfinItem.self, from: try JSONSerialization.data(withJSONObject: object))
    }
    func entry(_ item: JellyfinItem) -> LibraryEntry {
        LibraryEntry(item: ItemRecord(from: item, serverId: "s", syncedAt: Date()),
                     userData: UserDataRecord(itemId: item.id, from: item.userData, updatedAt: Date()))
    }

    t.suite("Downloads: a show kept ready") { t in
        t.test("the next ones follow the last one watched, or start at the one part way through") {
            let show = try [item("s0", 1, season: 0)] + (1...6).map { try item("e\($0)", $0, played: $0 <= 2) }
            t.expectEqual(KeptShow.upcoming(show, count: 3).map(\.id), ["e3", "e4", "e5"])
            let skipped = try [item("e1", 1, played: true), item("e2", 2), item("e4", 4, played: true), item("e5", 5)]
            t.expectEqual(KeptShow.upcoming(skipped, count: 1).map(\.id), ["e5"], "one skipped long ago is not next")
            let under = try [item("e1", 1, played: true), item("e2", 2, at: 5), item("e4", 4, played: true), item("e5", 5)]
            t.expectEqual(KeptShow.upcoming(under, count: 2).map(\.id), ["e2", "e5"])
            t.expectEqual(KeptShow.upcoming(try [item("s0", 1, season: 0), item("e1", 1)], count: 1).map(\.id), ["e1"])
        }
        t.test("only what came by itself goes by itself, once watched") {
            let show = try (1...6).map { try item("e\($0)", $0, played: $0 <= 3) }
            let plan = KeptShow(id: "show", count: 2, saved: ["e2", "e4", "unlisted"]).plan(show, here: ["e2", "e3", "e4", "unlisted"])
            t.expectEqual(plan.fetch, ["e5"])
            t.expectEqual(plan.drop, ["e2"], "e3 was saved by hand, and one the server doesn't list isn't taken for watched")
        }
        t.test("the shows are remembered, each room its own, and stopping forgets one") {
            let defaults = scratchDefaults()
            KeptShows.keep(KeptShow(id: "a", count: 3), in: defaults)
            KeptShows.keep(KeptShow(id: "b", count: 5, saved: ["x"]), in: defaults)
            KeptShows.keep(KeptShow(id: "a", count: 0), in: defaults)
            t.expectEqual(KeptShows.all(in: defaults), [KeptShow(id: "b", count: 5, saved: ["x"])])
            t.expectEqual(KeptShows.count("a", in: defaults), 0)
            t.expect(RoomPreferences.keys.contains(KeptShows.storageKey) && RoomPreferences.startsEmpty.contains(KeptShows.storageKey))
        }
    }

    t.suite("Downloads: a trip, and room for it") { t in
        t.test("a trip counts what is here and what was taken out again") {
            var trip = DownloadTrip(minutes: 180, here: 30, titles: try (1...4).map { PackedTitle(entry: entry(try item("e\($0)", $0)), bytes: 100) }
                + [PackedTitle(entry: entry(try item("film", 0, type: "Movie")), bytes: 900)])
            t.expectEqual([trip.packed, trip.short], [150, 0])
            t.expectEqual(trip.batches.map(\.which), ["Season 1, episodes 1 to 4", ""])
            trip.left = ["show"]
            t.expectEqual([trip.packed, trip.short, Int(trip.bytes)], [30, 120, 900])
            trip.add(trip.titles)
            t.expectEqual(trip.titles.count, 5, "the same title twice is one")
        }
        t.test("room is made of the watched first, the largest of those first") {
            let clearing = DownloadClearing(saved: [(entry(try item("e1", 1, played: true)), 300), (entry(try item("e2", 2)), 300),
                                                    (entry(try item("old", 0, played: true, type: "Movie")), 900)])
            t.expectEqual(clearing.watched.map(\.id), ["old", "show"])
            t.expectEqual(clearing.unwatched.map(\.id), ["show"])
        }
        t.test("the page says how long it lasts, and what to go on with") {
            let entries = try [entry(item("e1", 1, played: true)), entry(item("e2", 2)), entry(item("n1", 1, show: "new")),
                               entry(item("film", 0, at: 10, type: "Movie"))]
            let groups = DownloadedGroups(records: entries.map {
                DownloadRecord(itemId: $0.id, serverId: "s", state: .complete, totalBytes: 1_000_000, requestedAt: Date())
            }, entries: entries)
            t.expectEqual(groups.goingOn.map(\.id), ["film", "e2"], "a show not begun is not under way")
            t.expect(groups.about.hasPrefix("1 hr 20 to watch · "), groups.about)
            t.expectEqual(groups.shows.first { $0.id == "show" }?.line, "2 episodes, 1 unwatched")
        }
    }
}
