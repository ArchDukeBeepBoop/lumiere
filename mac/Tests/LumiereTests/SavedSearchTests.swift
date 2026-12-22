import Foundation
import LumiereKit
import TestKit

@MainActor
func registerSavedSearchTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    func fresh() -> UserDefaults {
        // One fixed name, emptied each time: a fresh name per test left a
        // preferences file behind for every run.
        let name = "lumiere.tests.saved"
        let d = UserDefaults(suiteName: name)!
        d.removePersistentDomain(forName: name)
        return d
    }
    let now = Date(timeIntervalSince1970: 2_000_000_000)

    t.suite("Search results can be kept") { t in
        // regression: leaving the search page lost what a search had turned up,
        // with no way to keep it (2026-12-15).
        t.test("regression: saved results outlive the search, titles and order kept") {
            let d = fresh()
            SavedSearches.save(term: " frieren ", itemIds: ["b", "a", "b", "c"], now: now, d)
            let all = SavedSearches.all(d)
            t.expectEqual(all.count, 1)
            t.expectEqual(all.first?.term, "frieren")
            t.expectEqual(all.first?.itemIds, ["b", "a", "c"])
            t.expectEqual(all.first?.savedAt, now)
        }
        t.test("saving the same words again replaces that save, keeping its identity") {
            let d = fresh()
            let first = SavedSearches.save(term: "Alien", itemIds: ["1"], now: now, d)
            SavedSearches.save(term: "dune", itemIds: ["2"], now: now, d)
            let again = SavedSearches.save(term: "alien", itemIds: ["1", "3"], now: now.addingTimeInterval(60), d)
            let all = SavedSearches.all(d)
            t.expectEqual(all.map(\.term), ["alien", "dune"])
            t.expectEqual(all.first?.itemIds, ["1", "3"])
            t.expectEqual(again?.id, first?.id)
        }
        t.test("nothing to keep saves nothing") {
            let d = fresh()
            t.expect(SavedSearches.save(term: "x", itemIds: [], d) == nil)
            t.expect(SavedSearches.save(term: "  ", itemIds: ["1"], d) == nil)
            t.expect(SavedSearches.all(d).isEmpty)
        }
        t.test("removing one leaves the others") {
            let d = fresh()
            let a = SavedSearches.save(term: "a", itemIds: ["1"], d)!
            SavedSearches.save(term: "b", itemIds: ["2"], d)
            SavedSearches.remove(id: a.id, d)
            t.expectEqual(SavedSearches.all(d).map(\.term), ["b"])
        }
        t.test("the list is bounded, newest kept") {
            let d = fresh()
            for i in 0..<(SavedSearches.limit + 5) { SavedSearches.save(term: "t\(i)", itemIds: ["\(i)"], d) }
            let all = SavedSearches.all(d)
            t.expectEqual(all.count, SavedSearches.limit)
            t.expectEqual(all.first?.term, "t\(SavedSearches.limit + 4)")
        }
        t.test("regression: an unreadable list is never overwritten by the next save") {
            let d = fresh()
            let junk = Data("not json".utf8)
            d.set(junk, forKey: SavedSearches.key)
            t.expect(SavedSearches.save(term: "x", itemIds: ["1"], d) == nil)
            t.expect(d.data(forKey: SavedSearches.key) == junk, "the stored searches were replaced")
        }
        t.test("Save keeps the selected results when some are selected, else all, in the order shown") {
            t.expectEqual(SavedSearches.idsToKeep(results: ["a", "b", "c"], selected: ["c", "a"]), ["a", "c"])
            t.expectEqual(SavedSearches.idsToKeep(results: ["a", "b"], selected: []), ["a", "b"])
        }
        t.test("regression: each room keeps its own searches, saved and recent") {
            // Recent searches typed in the private room were listed outside it.
            t.expect(RoomPreferences.keys.contains(SavedSearches.key))
            t.expect(RoomPreferences.keys.contains("recentSearches"))
            t.expect(source("Sources/Lumiere/Search/SearchNames.swift").contains(#"static let key = "recentSearches""#))
        }
        t.test("saved titles are read through the privacy rule") {
            let kit = source("Sources/LumiereKit/Library/SavedSearches.swift")
            t.expect(kit.contains("await visible(try await entriesById(saved.itemIds))"))
        }
        t.test("the saved list is offered on the empty search page, and Save on results") {
            let view = source("Sources/Lumiere/Search/SearchView.swift")
            t.expect(view.contains("SavedSearchesList("))
            t.expect(view.contains("resultsGrid(results) { resultsHeader }"))
            t.expect(source("Sources/Lumiere/Search/SearchView+Saved.swift").contains("SavedSearches.save(term: query"))
        }
    }
}
