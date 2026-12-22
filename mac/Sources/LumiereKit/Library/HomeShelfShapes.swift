import Foundation

/// The shape of a home shelf's cards: portrait posters, or wide landscape
/// cards cut from each title's backdrop.
public enum ShelfShape: String, Sendable {
    case poster, wide
}

/// Which shelves go wide when Home's shelves are varied (`Preference.homeVariedShelves`).
///
/// Every row but Continue Watching and Next Up was a row of posters, so Home
/// read as one long strip of the same rectangle. Varied, the shelves that are
/// about discovering something — what just arrived, what follows what you
/// watched, the next film of a series — show the picture rather than the
/// cover, and the Latest rows take turns, so no two wide rows run together
/// from there. Rows of things you are already working through, the rankings
/// and pinned collections stay posters.
public enum HomeShelfShapes {
    /// `latestPosition`: which Latest row this is, from 0, for the rows that alternate.
    public static func shape(for section: HomeSection, latestPosition: Int = 0, varied: Bool) -> ShelfShape {
        guard varied else { return .poster }
        switch section {
        case .recentlyAdded, .becauseYouWatched, .continueSeries:
            return .wide
        case .latest:
            return latestPosition % 2 == 1 ? .wide : .poster
        default:
            return .poster
        }
    }
}
