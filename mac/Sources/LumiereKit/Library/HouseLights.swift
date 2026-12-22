import Foundation

/// The one motion in the identity (IDENTITY.md §6): opening a title dims the
/// house lights, closing it brings them up. Pure, so its timings and its
/// Reduce Motion and off paths are tested without a window.
public enum HouseLights {
    public enum Change: Sendable { case down, up, picture }

    /// How far the sidebar dims on a title's page. Not the plan's 0%: a sidebar
    /// you cannot see is a way back you cannot find. Pointing at it brings it up.
    public static let dimLevel = 0.18

    /// Seconds for a change, or nil for no animation. Off is instant, as before;
    /// Reduce Motion is one short crossfade whichever way it goes.
    public static func duration(_ change: Change, reduceMotion: Bool, enabled: Bool) -> Double? {
        guard enabled else { return nil }
        if reduceMotion { return 0.15 }
        switch change {
        case .down: return 0.45
        case .up: return 0.30
        case .picture: return 0.25
        }
    }

    /// The sidebar's opacity: dimmed only on a title's page, with the setting on,
    /// and never while it is open under the pointer or the keyboard.
    public static func sidebarOpacity(onTitle: Bool, sidebarOpen: Bool, enabled: Bool) -> Double {
        enabled && onTitle && !sidebarOpen ? dimLevel : 1
    }

    /// How far the house lights come up while the credits roll and the Next
    /// card is offered: a wash over the picture, never a cut to black.
    public static let creditsLevel = 0.35

    public static func creditsOpacity(enabled: Bool) -> Double {
        enabled ? creditsLevel : 0
    }
}
