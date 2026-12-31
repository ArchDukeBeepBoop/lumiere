import Foundation

/// A show's films among its seasons, and its sister shows at the head of Related.
///
/// Both read the show's collection (`LibraryRepository.franchise(for:)`), the one
/// statement of what belongs together, so the season row, the franchise strip and
/// Related can never disagree about it.
public enum FranchiseOrdering {

    /// One tile of the season row.
    public enum SeasonRowItem: Identifiable, Sendable {
        case season(LibraryEntry)
        case film(LibraryEntry)

        public var entry: LibraryEntry {
            switch self { case .season(let e), .film(let e): return e }
        }
        public var id: String { entry.id }
    }

    /// The seasons with the franchise's films placed by release date.
    ///
    /// A film follows the last season that began on or before it — a 2022 film
    /// sits after the season that began in 2021 and before the one that began in
    /// 2023. A film older than every season leads the row. Seasons keep the order
    /// they came in (`orderedAsSeasons`, Specials last); Specials is never
    /// counted as a place a film can follow, and a film with no date goes after
    /// the numbered seasons, where nothing claims it belongs earlier.
    public static func seasonRow(seasons: [LibraryEntry], films: [LibraryEntry]) -> [SeasonRowItem] {
        let regular = seasons.filter { !$0.isSpecialsSeason }
        let specials = seasons.filter { $0.isSpecialsSeason }
        var row: [SeasonRowItem] = []
        var pending = films.sorted { (date($0) ?? .distantFuture) < (date($1) ?? .distantFuture) }
        for season in regular {
            // Films released before this season began go in front of it.
            if let start = date(season) {
                while let film = pending.first, let released = date(film), released < start {
                    row.append(.film(film)); pending.removeFirst()
                }
            }
            row.append(.season(season))
        }
        row += pending.map { .film($0) }
        row += specials.map { .season($0) }
        return row
    }

    /// Related, with the franchise's other shows first, in release order.
    ///
    /// The server's similarity answer is often only a shared genre; a spin-off
    /// in the same collection is the stronger relation, so it leads. Films are
    /// not moved here: they have the season row. Nothing is listed twice.
    public static func related(similar: [LibraryEntry], franchise: [LibraryEntry], currentId: String) -> [LibraryEntry] {
        let shows = franchise
            .filter { $0.item.itemType == .series && $0.id != currentId }
            .sorted { (date($0) ?? .distantFuture) < (date($1) ?? .distantFuture) }
        let ids = Set(shows.map(\.id))
        return shows + similar.filter { !ids.contains($0.id) && $0.id != currentId }
    }

    /// The parts to list of a long franchise: `most` of them, with the one being looked at in
    /// the middle where it can be. All of them, where folding would hide only one or two.
    public static func shown(of count: Int, around current: Int?, most: Int = 7) -> Range<Int> {
        guard count > most + 2 else { return 0..<count }
        let first = min(max((current ?? 0) - most / 2, 0), count - most)
        return first..<(first + most)
    }

    /// The premiere, else the first of January of its year.
    static func date(_ entry: LibraryEntry) -> Date? {
        if let premiere = entry.item.premiereDate { return premiere }
        guard let year = entry.item.productionYear else { return nil }
        return DateComponents(calendar: Calendar(identifier: .gregorian),
                              timeZone: TimeZone(identifier: "UTC"), year: year, month: 1, day: 1).date
    }
}
