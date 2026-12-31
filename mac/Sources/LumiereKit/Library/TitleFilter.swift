import Foundation
import GRDB

/// What a library is narrowed to: the filter bar's state, and the one place it
/// becomes SQL. The grid, its count and its A–Z rail all apply this, so none of
/// them can describe different titles.
public struct TitleFilter: Equatable, Sendable {

    public enum Field: String, CaseIterable, Sendable, Identifiable {
        case genre, tag, studio, year, season, format, status, language
        case audio, subtitles, country, quality

        public var id: String { rawValue }

        public var title: String {
            switch self {
            case .genre: return "Genres"
            case .tag: return "Tags"
            case .studio: return "Studio"
            case .year: return "Year"
            case .season: return "Season"
            case .format: return "Format"
            case .status: return "Status"
            case .language: return "Language"
            case .audio: return "Audio"
            case .subtitles: return "Subtitles"
            case .country: return "Country"
            case .quality: return "Quality"
            }
        }

        /// A title holds many of these at once, so two picked means both:
        /// Comedy and Romance is a romantic comedy. Of the others it has one, so
        /// two picked means either: 2023 or 2024.
        public var needsAll: Bool {
            switch self {
            case .genre, .tag, .audio, .subtitles: return true
            default: return false
            }
        }
    }

    public enum Watch: String, CaseIterable, Sendable {
        case unwatched, started, watched
        public var title: String {
            switch self {
            case .unwatched: return "Unwatched"
            case .started: return "Started"
            case .watched: return "Watched"
            }
        }
    }

    public enum Length: String, CaseIterable, Sendable {
        case short, medium, long, epic
        public var title: String {
            switch self {
            case .short: return "Under 30 min"
            case .medium: return "30–90 min"
            case .long: return "90 min–2 hr"
            case .epic: return "Over 2 hr"
            }
        }
        var minutes: ClosedRange<Int> {
            switch self {
            case .short: return 1...29
            case .medium: return 30...89
            case .long: return 90...119
            case .epic: return 120...100_000
            }
        }
    }

    public var chosen: [Field: Set<String>] = [:]
    public var minimumRating: Double?
    public var watch: Watch?
    public var length: Length?
    public var favouritesOnly = false
    /// Titles whose file is not all there, and shows with such an episode. See `IncompleteVideo`.
    public var incompleteOnly = false

    public init() {}

    public static let none = TitleFilter()

    public subscript(field: Field) -> Set<String> {
        get { chosen[field] ?? [] }
        set { chosen[field] = newValue.isEmpty ? nil : newValue }
    }

    public mutating func toggle(_ value: String, in field: Field) {
        self[field] = self[field].symmetricDifference([value])
    }

    public var isEmpty: Bool { self == .none }

    /// What is narrowing the wall, one entry a value, for the chips under the bar.
    public var count: Int {
        chosen.values.reduce(0) { $0 + $1.count }
            + [minimumRating != nil, watch != nil, length != nil, favouritesOnly, incompleteOnly].filter { $0 }.count
    }

    // MARK: - As shown

    /// "Winter", "Japanese", "Airing": a stored value in words.
    public static func label(_ value: String, in field: Field, locale: Locale = .current) -> String {
        switch field {
        case .season:
            return Int(value).flatMap(AnimeSeason.Quarter.init(rawValue:))?.name ?? value
        case .language, .audio, .subtitles:
            return locale.localizedString(forLanguageCode: value) ?? value
        case .country:
            return LibraryRepository.countryName(value, locale: locale)
        case .status:
            return value == "airing" ? "Airing now" : value.capitalized
        default:
            return value
        }
    }

    /// "Winter 2024" where one season of one year is what is on the page.
    public var heading: String? {
        guard self[.year].count == 1, self[.season].count == 1,
              let year = self[.year].first, let season = self[.season].first else { return nil }
        return "\(Self.label(season, in: .season)) \(year)"
    }

    // MARK: - As SQL

    /// Clauses over `item`, all of which must hold.
    var clauses: [(sql: String, arguments: StatementArguments)] {
        var out: [(sql: String, arguments: StatementArguments)] = []
        for field in Field.allCases {
            let values = self[field].sorted()
            guard !values.isEmpty else { continue }
            let each = values.map { Self.clause($0, field) }
            if field.needsAll {
                out += each
            } else {
                out.append(("(" + each.map(\.sql).joined(separator: " OR ") + ")",
                            each.map(\.arguments).reduce(StatementArguments(), +)))
            }
        }
        if let minimumRating {
            out.append(("item.communityRating >= ?", [minimumRating]))
        }
        if let length {
            out.append(("item.runTimeTicks BETWEEN ? AND ?",
                        [length.minutes.lowerBound * 600_000_000, (length.minutes.upperBound + 1) * 600_000_000 - 1]))
        }
        if favouritesOnly {
            out.append(("EXISTS (SELECT 1 FROM userData u WHERE u.itemId = item.id AND u.isFavorite = 1)", []))
        }
        if incompleteOnly {
            out.append(("(COALESCE(item.missing, '') <> '' OR item.id IN (SELECT e.seriesId FROM item e WHERE COALESCE(e.missing, '') <> ''))", []))
        }
        switch watch {
        case .watched: out.append((Self.watchedSQL, []))
        case .unwatched: out.append(("NOT " + Self.watchedSQL, []))
        case .started: out.append(("NOT " + Self.watchedSQL + " AND " + Self.startedSQL, []))
        case nil: break
        }
        return out
    }

    /// `LibraryEntry.isPlayed`, for a query: a show by its unplayed count, which
    /// the server keeps when it leaves the show's own flag unset.
    static let watchedSQL = """
        EXISTS (SELECT 1 FROM userData u WHERE u.itemId = item.id AND CASE
            WHEN item.type IN ('Series', 'Season') AND u.unplayedItemCount IS NOT NULL THEN u.unplayedItemCount = 0
            ELSE u.played = 1 END)
        """

    static let startedSQL = """
        EXISTS (SELECT 1 FROM userData u WHERE u.itemId = item.id AND (u.playbackPositionTicks > 0
            OR (item.type = 'Series' AND item.childCount > 0
                AND EXISTS (SELECT 1 FROM item e JOIN userData w ON w.itemId = e.id
                            WHERE e.seriesId = item.id AND e.type = 'Episode' AND w.played = 1))))
        """

    private static func clause(_ value: String, _ field: Field) -> (sql: String, arguments: StatementArguments) {
        switch field {
        case .genre: return (LibraryRepository.genreMatchSQL, [LibraryRepository.genrePattern(value)])
        case .studio: return (LibraryRepository.studioMatchSQL, [LibraryRepository.studioPattern(value)])
        case .country: return (LibraryRepository.countryMatchSQL, [LibraryRepository.studioPattern(value)])
        case .year: return ("\(yearSQL) = ?", [Int(value) ?? 0])
        case .season: return ("(\(quarterSQL)) = ?", [Int(value) ?? 0])
        default:
            return ("EXISTS (SELECT 1 FROM fact f WHERE f.itemId = item.id AND f.kind = ? AND f.value = ?)",
                    [field.rawValue, value])
        }
    }

    /// The year it came out; the year it is filed under where no date is known.
    static let yearSQL = "COALESCE(CAST(substr(item.releaseDate, 1, 4) AS INTEGER), item.productionYear)"
    static let quarterSQL = "(CAST(substr(item.releaseDate, 6, 2) AS INTEGER) + 2) / 3"
}

extension QueryInterfaceRequest<ItemRecord> {
    func filter(_ filter: TitleFilter) -> Self {
        filter.clauses.reduce(self) { $0.filter(sql: $1.sql, arguments: $1.arguments) }
    }
}
