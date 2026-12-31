import Foundation

/// One offer at the end of an episode, and one countdown.
///
/// At the credits the player used to put up to three things on screen at once:
/// Skip Credits, a Next Episode pill with its own ten-second countdown and a
/// Watch Credits button over it, and the Up Next stage with a second countdown
/// of its own. Keep Watching on the stage brought the pill back counting down
/// again, so declining the next episode started it anyway ten seconds later.
///
/// Now: where a next episode is offered, Skip Credits is not (the next episode
/// is the way past them); the stage, when it is on, is the offer, and nothing
/// else shows; once you choose to stay for the credits, nothing counts down
/// again for that episode.
public enum EndOfEpisodeOffer {
    public enum Surface: Equatable, Sendable {
        case none
        case pill(countsDown: Bool)
        case stage(countsDown: Bool)
    }

    /// - Parameters:
    ///   - nextOffered: the Next Episode moment has come for an episode that has one.
    ///   - keptWatching: Keep Watching or Watch Credits was chosen for this episode.
    public static func surface(nextOffered: Bool, stageEnabled: Bool,
                               keptWatching: Bool, autoplays: Bool) -> Surface {
        guard nextOffered else { return .none }
        let counts = autoplays && !keptWatching
        // Keep Watching gives the picture back full size: the small pill stays
        // as the way on, silent.
        return stageEnabled && !keptWatching ? .stage(countsDown: counts) : .pill(countsDown: counts)
    }

    /// Whether the end of this video is a moment for the offer at all.
    ///
    /// A home video has no credits to sit out, so by choice it has none, card or countdown. One
    /// case is left: several have played by themselves, and the player has stopped to ask whether
    /// anyone is there. With nothing on screen that would look like a player that had hung.
    public static func isOffered(afterClip: Bool, clipsOffered: Bool, isAskingAtTheEnd: Bool) -> Bool {
        !afterClip || clipsOffered || isAskingAtTheEnd
    }

    /// Whether a skip offer with this label shows beside the next-episode offer.
    public static func showsSkip(label: String, nextOffered: Bool) -> Bool {
        !(nextOffered && label == "Skip Credits")
    }
}
