import AppKit
import Observation

/// Ends every card's hover when Lumiere stops being active or its window loses
/// key — one observer for the whole app.
///
/// A window that is not key, or an app that is not active, is not always told
/// the pointer left, and a grid card stayed enlarged with the pointer at the
/// Dock. The first fix had every card subscribe to both notifications itself:
/// hundreds of registrations, and AppKit posts notifications constantly during
/// layout, each post scanning all of them — the main thread pinned at 100% in
/// `CFXNotificationRegistrarFindName`. Cards now read `epoch`, which costs an
/// observation and no registration at all.
@MainActor
@Observable
final class HoverReset {
    static let shared = HoverReset()

    /// Bumped each time hovers should end.
    private(set) var epoch = 0

    private init() {
        Self.observe()
    }

    fileprivate func bump() { epoch &+= 1 }

    /// Nonisolated, so the closures are too: they are called by Foundation, on
    /// the main queue asked for, and hop explicitly rather than by inheritance.
    private nonisolated static func observe() {
        let center = NotificationCenter.default
        for name in [NSApplication.didResignActiveNotification, NSWindow.didResignKeyNotification] {
            center.addObserver(forName: name, object: nil, queue: .main) { _ in
                MainActor.assumeIsolated { HoverReset.shared.bump() }
            }
        }
    }
}
