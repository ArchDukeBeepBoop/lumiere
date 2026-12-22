import Foundation
import TestKit
import LumiereKit

@MainActor
func registerGridLayoutCacheTests(_ t: TestRunner) async {
    func entry(_ id: String, _ date: String, name: String? = nil) -> LibraryEntry {
        let data = try! JSONSerialization.data(withJSONObject: [
            "Id": id, "Name": name ?? id, "Type": "Series", "PremiereDate": date + "T00:00:00Z"])
        let item = ItemRecord(from: try! JellyfinClient.decoder.decode(JellyfinItem.self, from: data),
                              serverId: "s", syncedAt: Date())
        return LibraryEntry(item: item, userData: nil)
    }
    t.suite("Grid layout cache") { t in
        // regression: the release-date sort regrouped every title into seasons
        // on every redraw, which made it slow to respond in the private room.
        t.test("regression: redraws with the same rows reuse the season grouping") {
            let cache = GridLayoutCache()
            let rows = [entry("a", "2024-10-05"), entry("b", "2024-10-20"), entry("c", "2024-04-01")]
            let first = cache.layout(entries: rows, seasonal: true)
            for _ in 0..<50 { _ = cache.layout(entries: rows, seasonal: true) }
            t.expectEqual(cache.builds, 1, "a redraw must not regroup")
            t.expectEqual(first.sections.map(\.entryIDs), [["a", "b"], ["c"]])
        }
        t.test("a new page, a new order or an edited row regroups, and the edit shows") {
            let cache = GridLayoutCache()
            var rows = [entry("a", "2024-10-05"), entry("b", "2024-04-01")]
            _ = cache.layout(entries: rows, seasonal: true)
            rows.append(entry("c", "2023-01-01"))
            t.expectEqual(cache.layout(entries: rows, seasonal: true).sections.count, 3)
            t.expectEqual(cache.layout(entries: rows, seasonal: false).sections.count, 1)
            rows[0] = entry("a", "2024-10-05", name: "Renamed")
            t.expectEqual(cache.layout(entries: rows, seasonal: false).byID["a"]?.item.name, "Renamed",
                          "a row swapped in place with the same id must not show stale")
            t.expectEqual(cache.builds, 4)
        }
    }
}
