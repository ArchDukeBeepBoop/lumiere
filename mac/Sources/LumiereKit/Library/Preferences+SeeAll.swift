/// Card sizes on the See All pages, one for each kind of card. Each starts at the
/// size the shelf it came from uses.
public extension Preference {
    static let seeAllPosterWidth = IntKey("seeAllPosterWidth", default: 200)
    static let seeAllStillWidth = IntKey("seeAllStillWidth", default: 448)
    /// Loose videos in the private room, smaller than Continue Watching's stills.
    static let seeAllFrameWidth = IntKey("seeAllFrameWidth", default: 264)
}

public extension LibraryGrouping {
    /// The one library picked on a See All page, or all of them. A picked library
    /// whose last title has just gone shows everything again, not an empty page.
    static func showing(_ library: String?, of sections: [Section]) -> [Section] {
        let picked = sections.filter { $0.id == library }
        return picked.isEmpty ? sections : picked
    }
}
