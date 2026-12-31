import Foundation
import TestKit
import LumiereKit

/// Films in the season row, sister shows at the head of Related.
@MainActor
func registerFranchiseOrderingTests(_ t: TestRunner) {

    func entry(_ id: String, _ type: String, index: Int? = nil, premiere: String? = nil, year: Int? = nil) throws -> LibraryEntry {
        var object: [String: Any] = ["Id": id, "Name": id, "Type": type]
        if let index { object["IndexNumber"] = index }
        if let premiere { object["PremiereDate"] = premiere + "T00:00:00.0000000Z" }
        if let year { object["ProductionYear"] = year }
        let data = try JSONSerialization.data(withJSONObject: object)
        let item = try JellyfinClient.decoder.decode(JellyfinItem.self, from: data)
        return LibraryEntry(item: ItemRecord(from: item, serverId: "s", syncedAt: Date()), userData: nil)
    }

    t.suite("Franchise ordering") { t in

        t.test("regression: a film sits between the seasons it was released between") {
            let seasons = [try entry("s1", "Season", index: 1, premiere: "2021-04-01"),
                           try entry("s2", "Season", index: 2, premiere: "2023-07-01"),
                           try entry("sp", "Season", index: 0)]
            let films = [try entry("late", "Movie", premiere: "2024-03-01"),
                         try entry("mid", "Movie", premiere: "2022-06-01"),
                         try entry("early", "Movie", year: 2019),
                         try entry("undated", "Movie")]
            let row = FranchiseOrdering.seasonRow(seasons: seasons, films: films).map(\.id)
            t.expectEqual(row, ["early", "s1", "mid", "s2", "late", "undated", "sp"])
        }

        t.test("a long franchise is listed around the title being looked at") {
            t.expectEqual(FranchiseOrdering.shown(of: 45, around: 20), 17..<24)
            t.expectEqual(FranchiseOrdering.shown(of: 45, around: 0), 0..<7)
            t.expectEqual(FranchiseOrdering.shown(of: 45, around: 44), 38..<45)
            t.expectEqual(FranchiseOrdering.shown(of: 9, around: 8), 0..<9)
            t.expectEqual(FranchiseOrdering.shown(of: 10, around: nil), 0..<7)
        }

        t.test("no films: the seasons are untouched") {
            let seasons = [try entry("s1", "Season", index: 1), try entry("s2", "Season", index: 2)]
            t.expectEqual(FranchiseOrdering.seasonRow(seasons: seasons, films: []).map(\.id), ["s1", "s2"])
        }

        t.test("regression: a show's sister shows lead Related in release order (The Good Wife)") {
            let franchise = [try entry("elsbeth", "Series", year: 2024),
                             try entry("goodwife", "Series", year: 2009),
                             try entry("goodfight", "Series", year: 2017),
                             try entry("film", "Movie", year: 2020)]
            let similar = [try entry("other", "Series"), try entry("elsbeth", "Series", year: 2024)]
            let related = FranchiseOrdering.related(similar: similar, franchise: franchise, currentId: "goodfight")
            t.expectEqual(related.map(\.id), ["goodwife", "elsbeth", "other"])
        }
    }
}
