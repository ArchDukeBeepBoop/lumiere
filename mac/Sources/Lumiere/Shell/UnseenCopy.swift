import AppKit
import LumiereKit
import SwiftUI

/// A demo copy that only draws a page to a file (`LUMIERE_PICTURE`) never shows itself: no window
/// to see or click, no Dock icon, no second icon in the menu bar. Somebody is using this Mac, and
/// one such window was once taken for Lumiere's own and given a password.
@MainActor
enum UnseenCopy {
    nonisolated static let isOn = DemoFixtures.isEnabled && ProcessInfo.processInfo.environment["LUMIERE_PICTURE"] != nil

    static func hide(_ window: NSWindow) {
        window.alphaValue = 0
        window.ignoresMouseEvents = true
        window.collectionBehavior = [.transient, .ignoresCycle]
    }
}

/// In the window from its first drawing, so it is hidden before it is on screen.
struct HidesUnseenCopy: NSViewRepresentable {
    final class Hider: NSView {
        override func viewWillMove(toWindow window: NSWindow?) {
            if let window { UnseenCopy.hide(window) }
        }
    }

    func makeNSView(context: Context) -> NSView { UnseenCopy.isOn ? Hider() : NSView() }
    func updateNSView(_ view: NSView, context: Context) {}
}
