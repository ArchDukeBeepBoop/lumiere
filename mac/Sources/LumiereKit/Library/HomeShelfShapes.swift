import Foundation

/// The shape of a home shelf's cards: portrait posters, or tickets, which lie
/// on their side: a cinema ticket, or the card its library calls for. See `CardStyle`.
///
/// The private room has its own two: a show's cover beside its episodes
/// (`ContactCard`), and loose videos as two rows of frames.
public enum ShelfShape: String, Sendable {
    case poster, ticket, contact, frames
}

/// Which shelves are tickets when Home's shelves are varied (`Preference.homeVariedShelves`).
///
/// A library's own shelf always wears its library's card, and no two libraries'
/// cards are alike. Shelves that mix libraries take turns with posters. A Top 10
/// is ranked posters: it is never a ticket, and the mixed shelf under it is.
/// Continue Watching and Next Up keep their stills, which show the scene you
/// stopped at.
public enum HomeShelfShapes {
    /// `sections`: what the page draws, in order, empty shelves already left out.
    public static func shape(for section: HomeSection, in sections: [HomeSection], varied: Bool,
                             librariesKeepCards: Bool = true) -> ShelfShape {
        guard varied, takesTurns(section) else { return .poster }
        var last = ShelfShape.poster
        for each in sections {
            if librariesKeepCards, case .latest = each {
                last = .ticket
            } else if takesTurns(each) {
                last = last == .poster ? .ticket : .poster
            } else if isRanking(each) {
                last = .poster
            }
            if each == section { return last }
        }
        return .poster
    }

    /// The private room's shapes. A shelf of loose videos is always frames and takes
    /// no turn; the shelves of shows take turns among themselves, contact sheets first.
    public static func roomShape(
        for section: HomeSection, in sections: [HomeSection], varied: Bool, isVideos: (HomeSection) -> Bool
    ) -> ShelfShape {
        guard varied, takesTurns(section) else { return .poster }
        if isVideos(section) { return .frames }
        let shows = sections.filter { !isVideos($0) }
        return shape(for: section, in: shows, varied: true, librariesKeepCards: false) == .ticket ? .contact : .poster
    }

    public static func takesTurns(_ section: HomeSection) -> Bool {
        switch section {
        case .finishSeason, .forgotten, .continueSeries, .becauseYouWatched, .recentlyAdded,
             .pinnedCollections, .latest:
            return true
        default:
            return false
        }
    }

    private static func isRanking(_ section: HomeSection) -> Bool {
        section == .topFilms || section == .topSeries || section == .topAnime
    }
}
