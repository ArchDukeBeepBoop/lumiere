import Foundation
import TestKit
import LumiereKit

/// Anime grids headed by season, and starred studios.
@MainActor
func registerSeasonAndStudioTests(_ t: TestRunner) {

    func entry(_ id: String, premiere: String?) -> LibraryEntry {
        var json: [String: Any] = ["Id": id, "Name": id, "Type": "Series"]
        if let premiere { json["PremiereDate"] = premiere + "T00:00:00.0000000Z" }
        let data = try! JSONSerialization.data(withJSONObject: json)
        let decoded = try! JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
        return LibraryEntry(item: ItemRecord(from: decoded, serverId: "s1", syncedAt: Date()), userData: nil)
    }

    t.suite("Anime season headings") { t in
        t.test("a grid sorted newest first is cut into headed seasons, in its own order") {
            let entries = [entry("a", premiere: "2024-10-05"), entry("b", premiere: "2024-12-28"),
                           entry("c", premiere: "2024-07-01"), entry("d", premiere: "2024-01-09")]
            let sections = AnimeSeasonSections.group(entries)
            t.expectEqual(sections.map(\.title), ["Fall 2024", "Summer 2024", "Winter 2024"])
            t.expectEqual(sections.map(\.entryIDs), [["a", "b"], ["c"], ["d"]])
        }
        t.test("a title with no premiere date gets its own heading, not a neighbour's season") {
            let sections = AnimeSeasonSections.group([entry("a", premiere: "2023-04-02"), entry("x", premiere: nil)])
            t.expectEqual(sections.map(\.title), ["Spring 2023", AnimeSeasonSections.unknownTitle])
        }
        t.test("the last day of a quarter stays in it: dates are read in UTC") {
            t.expectEqual(AnimeSeasonSections.group([entry("a", premiere: "2024-03-31")]).first?.title, "Winter 2024")
        }
        t.test("a season that recurs keeps headings distinct") {
            let sections = AnimeSeasonSections.group([entry("a", premiere: "2024-10-01"),
                                                      entry("b", premiere: nil),
                                                      entry("c", premiere: "2024-11-01")])
            t.expectEqual(Set(sections.map(\.id)).count, 3)
        }
    }

    t.suite("Favourite studios") { t in
        t.test("starring adds, starring again removes") {
            let starred = FavouriteStudioList.toggled("Bones", in: [])
            t.expectEqual(starred, ["Bones"])
            t.expectEqual(FavouriteStudioList.toggled("Bones", in: starred), [])
        }
        t.test("the same studio in another case is the same studio") {
            t.expect(FavouriteStudioList.contains("mappa", in: ["MAPPA"]))
            t.expectEqual(FavouriteStudioList.toggled("Mappa", in: ["MAPPA", "Bones"]), ["Bones"])
        }
        t.test("new stars go last; a blank name is never starred") {
            t.expectEqual(FavouriteStudioList.toggled("Trigger", in: ["Bones"]), ["Bones", "Trigger"])
            t.expectEqual(FavouriteStudioList.toggled("  ", in: ["Bones"]), ["Bones"])
        }
    }
}
