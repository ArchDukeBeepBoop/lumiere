import Foundation

/// The programme's eyebrows (IDENTITY.md §5): a small uppercase label over each
/// home shelf saying what kind of row it is, as a printed programme heads its
/// sections. The header under it still says which.
///
/// Nil where a row needs none: the hero has its own ("TONIGHT"), and rows that
/// are navigation rather than programme — libraries, genres, quick links —
/// would only be labelled "LINKS". Off entirely with
/// `Preference.programmeLabels`.
public enum ProgrammeLabel {
    public static let tonight = "TONIGHT"

    public static func text(for section: HomeSection, shown: Bool) -> String? {
        guard shown else { return nil }
        switch section {
        case .continueWatching: return "NOW SHOWING"
        case .nextUp: return "NEXT"
        case .finishSeason: return "NEARLY THERE"
        case .continueSeries, .continueFranchise: return "THE SERIES"
        case .becauseYouWatched: return "BECAUSE"
        case .forgotten: return "REDISCOVER"
        case .recentlyAdded, .latest: return "NEW ARRIVALS"
        case .topFilms, .topSeries, .topAnime: return "RANKED"
        case .pinnedCollections, .roomCollections: return "THE COLLECTION"
        case .spotlight, .quickLinks, .libraries, .genres: return nil
        }
    }
}
