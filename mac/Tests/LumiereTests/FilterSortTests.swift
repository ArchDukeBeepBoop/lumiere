import Foundation
import LumiereKit
import TestKit

@MainActor
func registerFilterSortTests(_ t: TestRunner) {
    let root = URL(fileURLWithPath: #filePath)
        .deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    func source(_ path: String) -> String {
        (try? String(contentsOf: root.appendingPathComponent(path), encoding: .utf8)) ?? ""
    }
    t.suite("Filter pages sort") { t in
        t.test("each page keeps the order it always had until one is chosen") {
            t.expect(FilterSort.genreDefault == FilterSort(.title, descending: false), "genre and studio: A–Z")
            t.expect(FilterSort.personDefault == FilterSort(.releaseDate, descending: true), "a person: newest first")
        }
        t.test("a choice survives being stored, direction included") {
            for sort in FilterSort.choices {
                for descending in [true, false] {
                    let chosen = FilterSort(sort, descending: descending)
                    t.expect(FilterSort(storage: chosen.storage, fallback: .genreDefault) == chosen, chosen.storage)
                }
            }
        }
        t.test("an unreadable or retired value is the page's default, never a stray sort") {
            for bad in ["", "title", "nonsense.asc", "title.sideways", "latestContent.desc", "watched.desc"] {
                t.expect(FilterSort(storage: bad, fallback: .personDefault) == .personDefault, bad)
            }
        }
        t.test("the server is asked by the names it sorts on, with the name breaking ties") {
            t.expect(FilterSort(.title).serverSortBy == ["SortName"])
            t.expect(FilterSort(.dateAdded).serverSortBy == ["DateCreated", "SortName"])
            t.expect(FilterSort(.releaseDate).serverSortBy == ["PremiereDate", "SortName"])
            t.expect(FilterSort(.rating).serverSortBy == ["CommunityRating", "SortName"])
            t.expect(FilterSort(.runtime).serverSortBy == ["Runtime", "SortName"])
        }
        t.test("the menu offers A–Z, date added, release date, rating and runtime") {
            t.expect(FilterSort.choices.map(FilterSort.label) == ["A–Z", "Date added", "Release date", "Rating", "Runtime"])
        }
        t.test("each room remembers its own sort") {
            t.expect(RoomPreferences.keys.contains(FilterSort.genreKey))
            t.expect(RoomPreferences.keys.contains(FilterSort.personKey))
        }
        t.test("regression: the pages no longer hard-code one order") {
            let genre = source("Sources/Lumiere/Home/GenreBrowseView.swift")
            t.expect(!genre.contains("sort: .title,"), "the genre and studio wall was A–Z only")
            t.expect(genre.contains("FilterSortControl(stored: $storedSort"))
            let people = source("Sources/LumiereKit/Library/LibraryRepository+People.swift")
            t.expect(people.contains("sortBy: sort.serverSortBy"), "a person's titles were newest-first only")
            t.expect(source("Sources/Lumiere/Detail/PersonView+Sections.swift").contains("FilterSortControl("))
        }
        t.test("a page arriving for the old order is dropped after a new one is chosen") {
            t.expect(source("Sources/Lumiere/Home/GenreBrowseView.swift").contains("guard generation == sortGeneration else { return }"))
            t.expect(source("Sources/Lumiere/Detail/PersonRoleListing.swift").contains("guard generation == sortGeneration else { return }"))
        }
    }
}
