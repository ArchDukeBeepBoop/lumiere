import Foundation

/// Which picture fills the Continue banner across Home.
///
/// The next title's own backdrop, first. A collection's backdrop can be one the
/// server designed — a theme collection's carries "COLLECTION" and its name set
/// into the image — and the banner crops it to a strip and writes its own
/// "Continue …" over it: the baked-in title cut off and running under the poster
/// and the labels. A title's backdrop is a still with nothing written on it.
/// The collection's is the fallback, so the banner is never left without art.
public enum BannerArt: Equatable, Sendable {
    case next, collection

    public static func choose(nextHasBackdrop: Bool, collectionHasBackdrop: Bool) -> BannerArt? {
        if nextHasBackdrop { return .next }
        if collectionHasBackdrop { return .collection }
        return nil
    }
}
