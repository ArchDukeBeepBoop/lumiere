import SwiftUI

/// A detail page rises into place when opened.
///
/// SwiftUI's zoom transition is iOS and tvOS only. Don't mark posters with
/// `matchedTransitionSource`: it does nothing on macOS, and its geometry
/// tracking on every tile made scrolling stutter.
struct PosterTransitionDestination: ViewModifier {

    /// Nil until the page has arrived, so the animation cannot re-fire.
    ///
    /// `.onAppear` alone fired again when the destination reappeared after a
    /// pop, so the page you came *back* to faded in as though it were new.
    @State private var hasArrived = false

    func body(content: Content) -> some View {
        content
            // Two small things rather than one large one: a lift and a fade.
            // Together they read as the page coming forward; a scale large
            // enough to notice on its own would be a page you have to wait for
            // before you can read it.
            .offset(y: hasArrived ? 0 : 14)
            .opacity(hasArrived ? 1 : 0)
            .animation(Theme.Motion.transition, value: hasArrived)
            .task {
                guard !hasArrived else { return }
                hasArrived = true
            }
            // Respected explicitly: the page must still arrive, it just arrives
            // already there.
            .transaction { transaction in
                if reduceMotion { transaction.animation = nil }
            }
    }

    @Environment(\.accessibilityReduceMotion) private var reduceMotion
}

extension View {

    /// Applied to a detail page as it is pushed.
    func posterTransitionDestination() -> some View {
        modifier(PosterTransitionDestination())
    }
}
