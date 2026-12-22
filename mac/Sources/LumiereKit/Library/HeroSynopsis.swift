import Foundation

/// Which synopsis the backdrop of a detail page reads.
///
/// Pure, and tested, because it has moved twice: the backdrop first read the
/// show's synopsis where people expected the episode's ("episode synopsis is
/// missing"), was changed to the episode's, and is now the show's again with
/// each episode's synopsis under its own still. The rule that must survive every
/// change: no page is left without a synopsis that exists, and whichever is
/// preferred, the other stands in when it is empty.
public enum HeroSynopsis {
    public static func text(
        episode: String?, show: String?, isSeriesPage: Bool, showsFirst: Bool
    ) -> String? {
        let order = isSeriesPage && showsFirst ? [show, episode] : [episode, show]
        return order.compactMap { $0?.trimmingCharacters(in: .whitespacesAndNewlines) }
            .first { !$0.isEmpty }
    }
}
