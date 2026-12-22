import Foundation

/// The grid's sections and id lookup, kept until the rows or their order change.
///
/// SwiftUI re-runs a body many times between changes — a hover, a focus ring,
/// a page landing — and the grid's body grouped every title into seasons and
/// rebuilt an id table each time. With a few hundred titles sorted by release
/// date that was felt as lag on every interaction. A class, so filling it from
/// inside `body` is not a state change that asks for another redraw.
@MainActor
public final class GridLayoutCache {
    public struct Layout: Sendable {
        public let sections: [AnimeSeasonSections.Section]
        public let byID: [String: LibraryEntry]
    }

    public init() {}

    private var key: Key?
    private var cached = Layout(sections: [], byID: [:])
    /// How many times it has actually regrouped. Tests read it.
    public private(set) var builds = 0

    private struct Key: Equatable {
        let entries: [LibraryEntry]
        let seasonal: Bool
    }

    public func layout(entries: [LibraryEntry], seasonal: Bool) -> Layout {
        // The rows themselves, not their ids: an edit swaps a row in place with
        // the same id, and its tile must show the edit. Unchanged, the array
        // shares its storage with the last one and compares at once.
        let fresh = Key(entries: entries, seasonal: seasonal)
        if fresh == key { return cached }
        key = fresh
        builds += 1
        let sections = seasonal
            ? AnimeSeasonSections.group(entries)
            : [.init(id: "all", title: "", entryIDs: entries.map(\.id))]
        // Entries keep the row they first came in; a duplicate id is the older one.
        cached = Layout(sections: sections,
                        byID: Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a }))
        return cached
    }
}
