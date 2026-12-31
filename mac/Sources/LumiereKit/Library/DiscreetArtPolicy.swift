import Foundation

/// Which libraries never show a frame from the episode on a wide card.
///
/// Continue Watching draws a 16:9 card per item and fills it with the best
/// wide picture it has: the show's backdrop, else the episode's own still.
/// Where the show has no backdrop — common in a library no provider covers — that fallback
/// is a frame from the video, on the front page, at 384 points wide. For those
/// libraries the card should show the *show's* artwork or nothing: its
/// backdrop, else its poster, never the frame.
///
/// Same shape as `RecentlyAddedPolicy`: libraries named private by default, any
/// library by choice.
public enum DiscreetArtPolicy {

    public static let storageKey = "discreetArtLibraryChoices"

    public static func excludedByDefault(_ library: LibraryRecord) -> Bool {
        RecentlyAddedPolicy.isNamedPrivate(library.name)
    }

    /// The libraries whose wide cards use show artwork only.
    public static func discreet(libraries: [LibraryRecord], stored: String?) -> Set<String> {
        let chosen = RecentlyAddedPolicy.choices(from: stored)
        return Set(libraries.filter { library in
            if let choice = chosen[library.id] { return choice }
            return excludedByDefault(library)
        }.map(\.id))
    }
}
