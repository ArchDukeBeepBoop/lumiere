import Foundation

/// The shape of a home shelf's cards: portrait posters, or tickets, which lie
/// on their side with the whole poster as the stub. See `TicketCard`.
public enum ShelfShape: String, Sendable {
    case poster, ticket
}

/// Which shelves are tickets when Home's shelves are varied (`Preference.homeVariedShelves`).
///
/// Shelves of titles take turns down the page as it is drawn, tickets first, so
/// no two like it sit together. A Top 10 is ranked posters: it is never a
/// ticket, and the shelf under it is. Continue Watching and Next Up keep their
/// stills, which show the scene you stopped at.
public enum HomeShelfShapes {
    /// `sections`: what the page draws, in order, empty shelves already left out.
    public static func shape(for section: HomeSection, in sections: [HomeSection], varied: Bool) -> ShelfShape {
        guard varied, takesTurns(section) else { return .poster }
        var last = ShelfShape.poster
        for each in sections {
            if takesTurns(each) {
                last = last == .poster ? .ticket : .poster
            } else if isRanking(each) {
                last = .poster
            }
            if each == section { return last }
        }
        return .poster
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
