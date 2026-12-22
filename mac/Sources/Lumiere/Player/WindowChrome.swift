import SwiftUI
import AppKit

/// Keeps the main window free of a title bar, in the library and the player alike.
///
/// The window used to carry a compact toolbar strip whose only contents were the
/// close, minimise and zoom buttons: a band across the top of every page, and a
/// pale bar over a film until playback stripped it. The scene now asks for
/// `.hiddenTitleBar`; this enforces the same thing on the `NSWindow`, because
/// SwiftUI can re-add a toolbar (a navigation title, a new scene) and nothing else
/// would take it away again.
///
/// The traffic lights stay, floating over the page: a window with no way to close
/// it is a trap. Pages keep clear of them (`Theme.Player.titleTopInset`, the pill
/// sidebar's top margin).
struct WindowChrome: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView {
        // Purely a handle on the window. It draws nothing.
        NSView(frame: .zero)
    }

    func updateNSView(_ view: NSView, context: Context) {
        // The window is not attached during the first update pass, so this waits a turn.
        DispatchQueue.main.async {
            guard let window = view.window else { return }
            Self.apply(to: window)
        }
    }

    static func apply(to window: NSWindow) {
        window.titleVisibility = .hidden
        window.titlebarAppearsTransparent = true
        window.styleMask.insert(.fullSizeContentView)
        // The toolbar is what paints the band; hiding the title alone is not enough.
        window.toolbar?.isVisible = false
    }
}

/// The traffic lights during playback: they come and go with the player's own
/// controls, so an idle film has nothing drawn over its top edge. Hiding the
/// title bar's container takes the back arrow a pushed page leaves there with it.
/// Restored whenever the player goes away, so the library never loses its buttons.
struct WindowButtons: NSViewRepresentable {
    let shown: Bool

    func makeNSView(context: Context) -> NSView { NSView(frame: .zero) }

    func updateNSView(_ view: NSView, context: Context) {
        let shown = self.shown
        DispatchQueue.main.async {
            guard let window = view.window else { return }
            Self.set(shown, in: window)
        }
    }

    static func dismantleNSView(_ view: NSView, coordinator: ()) {
        guard let window = view.window else { return }
        set(true, in: window)
    }

    /// The close button's superview is the title bar; its superview is the
    /// container holding the buttons and any accessory SwiftUI put there.
    static func set(_ shown: Bool, in window: NSWindow) {
        guard let bar = window.standardWindowButton(.closeButton)?.superview?.superview else { return }
        let alpha: CGFloat = shown ? 1 : 0
        guard bar.alphaValue != alpha else { return }
        NSAnimationContext.runAnimationGroup { context in
            context.duration = shown ? Theme.Motion.base : Theme.Motion.slow
            bar.animator().alphaValue = alpha
        }
    }
}
