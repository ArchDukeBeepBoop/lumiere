import Foundation

/// How a filter page — a genre, a studio, a person — orders its titles.
///
/// Those pages had one fixed order each: a genre or studio A–Z, a person newest
/// first. Now the page's own sort, from the choices that mean something for a
/// mixed wall of films and shows. Remembered per kind of page and per room
/// (`genreKey`, `personKey` are in `RoomPreferences.keys`).
public struct FilterSort: Equatable, Sendable {
    public var sort: LibraryRepository.Sort
    public var descending: Bool

    public init(_ sort: LibraryRepository.Sort, descending: Bool? = nil) {
        self.sort = sort
        self.descending = descending ?? sort.defaultDescending
    }

    /// What the menu offers. Not "Most watched": on a page gathering from every
    /// library it ranks a show's share against a film's yes-or-no.
    public static let choices: [LibraryRepository.Sort] = [.title, .dateAdded, .releaseDate, .rating, .runtime]

    /// Genre and studio walls: A–Z, as they always were.
    public static let genreKey = "filterPageSort"
    public static let genreDefault = FilterSort(.title)
    /// A person's titles: newest first, as they always were — a filmography is
    /// read as a career.
    public static let personKey = "personPageSort"
    public static let personDefault = FilterSort(.releaseDate)

    public static func label(_ sort: LibraryRepository.Sort) -> String {
        switch sort {
        case .title: return "A–Z"
        case .dateAdded: return "Date added"
        case .releaseDate: return "Release date"
        case .rating: return "Rating"
        case .runtime: return "Runtime"
        case .watched: return "Most watched"
        case .latestContent: return "Latest"
        case .trending: return "Trending"
        case .popularMonth: return "Popular this month"
        case .popularYear: return "Popular this year"
        case .popular: return "Most popular"
        case .best: return "Best rated"
        }
    }

    /// The server's names, for lists the server orders (a person's credits).
    /// Name breaks ties, so titles sharing a date — or with none, which is a
    /// large clump — keep a stable order from page to page.
    public var serverSortBy: [String] {
        switch sort {
        case .title: return ["SortName"]
        case .dateAdded: return ["DateCreated", "SortName"]
        case .releaseDate, .latestContent: return ["PremiereDate", "SortName"]
        case .rating, .best, .trending, .popularMonth, .popularYear, .popular: return ["CommunityRating", "SortName"]
        case .runtime: return ["Runtime", "SortName"]
        case .watched: return ["PlayCount", "SortName"]
        }
    }

    /// "releaseDate.desc", for `@AppStorage`.
    public var storage: String { sort.rawValue + (descending ? ".desc" : ".asc") }

    /// Reads a stored value. Anything unreadable, or a sort the menu no longer
    /// offers, is the page's default rather than a wall in a sort nobody chose.
    public init(storage: String, fallback: FilterSort) {
        let parts = storage.split(separator: ".")
        guard parts.count == 2, let sort = LibraryRepository.Sort(rawValue: String(parts[0])),
              Self.choices.contains(sort), parts[1] == "asc" || parts[1] == "desc" else {
            self = fallback
            return
        }
        self.init(sort, descending: parts[1] == "desc")
    }
}
