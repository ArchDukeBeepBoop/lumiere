import CoreGraphics

/// How a video thumbnail grows with the tile slider.
///
/// A folder's videos sat at a fixed width — the home screen's Continue
/// Watching card — and only the folder icons above them followed the slider,
/// so in a folder of videos the slider looked broken (2026-12-07). They now
/// scale with it, in proportion, and at the slider's default they are still
/// exactly the home card's width: that earlier promise is kept.
public enum TileScale {
    /// - Parameters:
    ///   - tile: the slider's value; `defaultTile` is where it starts.
    ///   - card: the width a thumbnail has at the default.
    public static func fileWidth(tile: Double, defaultTile: Double, card: CGFloat) -> CGFloat {
        guard defaultTile > 0 else { return card }
        return (card * CGFloat(tile / defaultTile)).rounded()
    }
}
