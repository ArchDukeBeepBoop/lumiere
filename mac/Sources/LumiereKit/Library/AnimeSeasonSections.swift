import Foundation

/// An anime grid sorted by release date, cut into headed seasons — "Fall 2024",
/// "Summer 2024" — the way the industry and every season chart list them.
///
/// Runs, not buckets: the grid pages in sorted order, so each heading starts
/// where its season begins and the order the sort chose is never rearranged.
/// A title with no premiere date gets its own heading rather than being folded
/// into whichever season happened to sit beside it.
public enum AnimeSeasonSections {
    public struct Section: Identifiable, Equatable, Sendable {
        /// The season's id ("2024-4"), or `unknownID`. Unique within a grouping.
        public let id: String
        public let title: String
        public let entryIDs: [String]

        public init(id: String, title: String, entryIDs: [String]) {
            self.id = id
            self.title = title
            self.entryIDs = entryIDs
        }
    }

    public static let unknownID = "unknown"
    public static let unknownTitle = "Release date unknown"

    public static func group(_ entries: [LibraryEntry]) -> [Section] {
        var sections: [Section] = []
        var currentKey: String?
        var currentTitle = ""
        var ids: [String] = []
        var used: [String: Int] = [:]

        func close() {
            guard let key = currentKey, !ids.isEmpty else { return }
            // A season can recur when the order is not by date within it (ties);
            // ids stay unique so SwiftUI can tell the headings apart.
            let n = used[key, default: 0]
            used[key] = n + 1
            sections.append(Section(id: n == 0 ? key : "\(key)#\(n)", title: currentTitle, entryIDs: ids))
        }

        for entry in entries {
            let season = entry.item.releaseDate.flatMap(AnimeSeason.init(date:))
            let key = season?.id ?? unknownID
            if key != currentKey {
                close()
                currentKey = key
                currentTitle = season?.title ?? unknownTitle
                ids = []
            }
            ids.append(entry.id)
        }
        close()
        return sections
    }
}

extension AnimeSeason {
    /// The season a premiere date falls in, read in UTC as the server stores it.
    /// Made once. A calendar per title, per screen update, was most of the
    /// cost of the release-date sort's season headings.
    private static let utc: Calendar = {
        var calendar = Calendar(identifier: .gregorian)
        calendar.timeZone = TimeZone(identifier: "UTC")!
        return calendar
    }()

    public init?(date: Date) {
        let parts = Self.utc.dateComponents([.year, .month], from: date)
        guard let year = parts.year, let month = parts.month else { return nil }
        self.init(year: year, month: month)
    }
}
