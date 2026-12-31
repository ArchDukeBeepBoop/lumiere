import AppKit
import SwiftUI

/// Says when the menu's window comes and goes. macOS keeps that window between
/// openings, so `.task` and `.onAppear` may run for the first one only.
struct MenuOpenings: NSViewRepresentable {
    let changed: (Bool) -> Void

    func makeNSView(context: Context) -> Watcher { Watcher(changed) }
    func updateNSView(_ view: Watcher, context: Context) {}

    final class Watcher: NSView {
        private let changed: (Bool) -> Void

        init(_ changed: @escaping (Bool) -> Void) {
            self.changed = changed
            super.init(frame: .zero)
        }

        required init?(coder: NSCoder) { nil }

        override func viewDidMoveToWindow() {
            super.viewDidMoveToWindow()
            NotificationCenter.default.removeObserver(self)
            guard let window else { return changed(false) }
            NotificationCenter.default.addObserver(
                self, selector: #selector(look), name: NSWindow.didChangeOcclusionStateNotification, object: window)
            NotificationCenter.default.addObserver(
                self, selector: #selector(look), name: NSWindow.didBecomeKeyNotification, object: window)
            look()
        }

        @objc private func look() {
            guard let window else { return changed(false) }
            changed(window.isVisible && (window.isKeyWindow || window.occlusionState.contains(.visible)))
        }
    }
}
