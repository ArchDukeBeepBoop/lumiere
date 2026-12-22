import CoreGraphics
import Foundation

/// Where the picture-in-picture window sits and how big it is.
///
/// The browsers' behaviour, as rules: the window keeps the video's shape, lives
/// in a corner of the screen, snaps to the nearest one when let go, and opens
/// where it was last left. Pure — the window controller asks, this answers — so
/// each rule is tested without a window.
public enum PiPGeometry {

    /// Width over height from the HUD's "1920 × 1080". 16:9 when unknown, and
    /// never something absurd: a 1-pixel-tall stream must not make a sliver.
    public static func aspect(fromResolution text: String?) -> CGFloat {
        let fallback: CGFloat = 16.0 / 9.0
        guard let text else { return fallback }
        let numbers = text.split(whereSeparator: { !$0.isNumber }).compactMap { Double($0) }
        guard numbers.count >= 2, numbers[0] > 0, numbers[1] > 0 else { return fallback }
        let ratio = CGFloat(numbers[0] / numbers[1])
        return min(max(ratio, 0.5), 3.0)
    }

    /// The smallest and largest a window may be, by width.
    public static let minWidth: CGFloat = 240
    public static func maxWidth(in screen: CGRect) -> CGFloat { screen.width * 0.6 }
    public static let defaultWidth: CGFloat = 400
    /// Clear of the screen's edge and the Dock, as the browsers leave it.
    public static let margin: CGFloat = 16

    /// A width clamped to the limits, and the height the aspect gives it.
    public static func size(width: CGFloat, aspect: CGFloat, in screen: CGRect) -> CGSize {
        let w = min(max(width, minWidth), max(minWidth, maxWidth(in: screen)))
        return CGSize(width: w.rounded(), height: (w / aspect).rounded())
    }

    /// The frame moved to whichever corner of the screen its centre is nearest.
    public static func snapped(_ frame: CGRect, in screen: CGRect) -> CGRect {
        let left = frame.midX < screen.midX
        let bottom = frame.midY < screen.midY
        let x = left ? screen.minX + margin : screen.maxX - margin - frame.width
        let y = bottom ? screen.minY + margin : screen.maxY - margin - frame.height
        return CGRect(x: x, y: y, width: frame.width, height: frame.height)
    }

    /// Where to open: the last frame if it still fits on this screen, otherwise
    /// the bottom-right corner at the default size.
    public static func opening(last: CGRect?, aspect: CGFloat, in screen: CGRect) -> CGRect {
        if let last, screen.contains(last) {
            let size = size(width: last.width, aspect: aspect, in: screen)
            return snapped(CGRect(origin: last.origin, size: size), in: screen)
        }
        let size = size(width: defaultWidth, aspect: aspect, in: screen)
        return snapped(CGRect(x: screen.maxX, y: screen.minY, width: size.width, height: size.height), in: screen)
    }
}
