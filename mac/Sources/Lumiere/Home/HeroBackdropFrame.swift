import LumiereKit
import SwiftUI

extension View {
    /// The banner's box: its own 16:9, within reason — floored so a narrow window
    /// still has room for the title block, capped so the shelves under it are not
    /// pushed off a large display — and the full width.
    ///
    /// One modifier for the banner and for the room Home holds for it while its
    /// titles are chosen (`HeroSpace.reserved`). Two copies of these numbers could
    /// differ by a point, and the page would move by that point when the banner
    /// replaced its placeholder: the bug the room exists to prevent, smaller.
    func heroBackdropFrame() -> some View {
        modifier(HeroFrame())
    }
}

private struct HeroFrame: ViewModifier {
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage(Preference.roomBackdropPercent.name) private var roomPercent = Preference.roomBackdropPercent.defaultValue

    func body(content: Content) -> some View {
        let size = HeroSize(percent: app?.isShowingPrivateLibraries == true ? roomPercent : 100,
                            aspect: Theme.Art.backdropAspect, floor: Theme.Art.heroHeight, cap: Theme.Art.heroHeightMax)
        content
            .aspectRatio(size.aspect, contentMode: .fit)
            .frame(minHeight: size.floor, maxHeight: size.cap)
            // The aspect box sets the *height* and nothing else. Once the window is
            // wider than 16:9 of the height cap — which is exactly what hiding the
            // sidebar does — a fitted box is narrower than the window, and the hero
            // was being drawn inside it: a band of artwork with bare page beside it.
            // Taking the full width back here, before any overlay, keeps the picture
            // full-bleed at any window size while the height still follows the
            // artwork's own shape.
            .frame(maxWidth: .infinity)
    }
}
