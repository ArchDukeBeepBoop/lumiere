import Foundation

/// The two orderings a season list needs, and why neither is the query's.
///
/// Split from LibraryRepository+Detail.swift for the project's 300-line rule, and
/// they belong together: both correct the same thing, which is that SQL can only
/// sort by a stored key and the key an episode stores says nothing useful when the
/// scraper never gave it numbers.
public extension Array where Element == LibraryEntry {
    /// Seasons in the order a person expects.
    ///
    /// Two fixes in one. Ordering by title is what the query does, and alphabetically
    /// "Season 10" comes before "Season 2" — so any show with ten or more seasons was
    /// listed wrongly. And Jellyfin numbers its specials season 0, which sorts it
    /// first, ahead of the episodes it is a supplement to.
    ///
    /// Sorted by season number with 0 moved to the end, so specials sit after the
    /// real seasons rather than in front of them. Seasons with no number keep to the
    /// back, ordered by name, since there is nothing better to say about them.
    var orderedAsSeasons: [LibraryEntry] {
        sorted { left, right in
            let a = left.item.indexNumber
            let b = right.item.indexNumber
            switch (a, b) {
            case (nil, nil):
                return left.item.name.localizedStandardCompare(right.item.name) == .orderedAscending
            case (nil, _): return false
            case (_, nil): return true
            case (let a?, let b?):
                // 0 is Specials: last, not first.
                if a == 0 { return false }
                if b == 0 { return true }
                return a < b
            }
        }
    }
}

public extension Array where Element == LibraryEntry {
    /// Specials by name, where an ordinary season goes by number: a scraper's
    /// numbering of OVAs and shorts is not a watching order.
    /// `CreditlessClassifier.ordered` runs afterwards.
    ///
    /// Read off the entries, since loose specials have no season row. A nil season
    /// number means the same as 0; the server leaves it out for an episode it
    /// couldn't place. In a season that mixes both, unnumbered episodes go to the
    /// end by name, or they would sort ahead of episode 1.
    var orderedAsSpecials: [LibraryEntry] {
        guard !isEmpty else { return self }
        let byName: (LibraryEntry, LibraryEntry) -> Bool = {
            $0.item.name.localizedStandardCompare($1.item.name) == .orderedAscending
        }

        if allSatisfy({ ($0.item.parentIndexNumber ?? 0) == 0 }) {
            return sorted(by: byName)
        }

        let unnumbered = filter { $0.item.indexNumber == nil }
        guard !unnumbered.isEmpty else { return self }
        return filter { $0.item.indexNumber != nil } + unnumbered.sorted(by: byName)
    }
}


public extension Array where Element == LibraryEntry {

    /// Episodes in the order the files say.
    ///
    /// - Parameter byFilename: the preference. On, filenames decide, compared as
    /// Finder does (`10` after `9`). Off, the episode number decides and the title
    /// breaks ties; an episode with no number goes last, by title.
    ///
    /// A season whose files are named more than one way goes by number either way:
    /// two naming schemes in one folder listed 8 to 12 before 1 to 7.
    func orderedAsEpisodes(byFilename: Bool) -> [LibraryEntry] {
        let finder: (String, String) -> Bool = {
            $0.localizedStandardCompare($1) == .orderedAscending
        }
        if byFilename && !namedMoreThanOneWay {
            return sorted { a, b in
                let left = a.item.path.map { ($0 as NSString).lastPathComponent } ?? a.item.name
                let right = b.item.path.map { ($0 as NSString).lastPathComponent } ?? b.item.name
                return finder(left, right)
            }
        }
        return sorted { a, b in
            switch (a.item.indexNumber, b.item.indexNumber) {
            case let (x?, y?) where x != y: return x < y
            case (nil, _?): return false
            case (_?, nil): return true
            // Unnumbered, or tied: by filename, in natural order. Loose files
            // filed as Specials often all carry the show's name — twenty-seven
            // called "Bright Mornings" — so the title told them apart in no order at
            // all; the filenames, numbered by whoever made them, do.
            default:
                let left = a.item.path.map { ($0 as NSString).lastPathComponent } ?? a.item.name
                let right = b.item.path.map { ($0 as NSString).lastPathComponent } ?? b.item.name
                return left == right ? finder(a.item.name, b.item.name) : finder(left, right)
            }
        }
    }

    /// Whether the files differ in what comes before their first digit — two
    /// release groups, or two ways of writing the number. A show whose own
    /// name has a digit (`86`, `Mob Psycho 100`) is still one naming.
    var namedMoreThanOneWay: Bool {
        let stems = Set(compactMap { entry -> Substring? in
            guard let path = entry.item.path else { return nil }
            let name = Substring((path as NSString).lastPathComponent)
            return name[..<(name.firstIndex { $0 >= "0" && $0 <= "9" } ?? name.endIndex)]
        })
        return stems.count > 1
    }
}

public extension LibraryEntry {

    /// Whether this season is the specials bag rather than a season of the show.
    ///
    /// Jellyfin models specials as "Season 0", which puts OVAs, recaps, picture
    /// dramas and creditless openings in the picker as a peer of Season 1. They
    /// are not a season: nothing in them continues anything, and a viewer
    /// choosing what to watch next is never choosing between "Season 2" and
    /// "the bag of extras".
    var isSpecialsSeason: Bool {
        item.itemType == .season && item.indexNumber == 0
    }

    /// What a season is called in the picker.
    ///
    /// "Extras" rather than "Specials" or "Season 0": it is what the strip
    /// actually holds, and it is the word that stops it reading as a numbered
    /// season with an unusual name.
    var seasonPickerName: String {
        isSpecialsSeason ? "Extras" : item.name
    }
}
