import Foundation

/// What the top of Home holds: the banner, the banner's room while its titles are
/// still being chosen, or nothing.
///
/// The banner's titles are chosen last, after the shelves, and the banner took no
/// room until they were. When it filled in above the shelves, macOS kept the row
/// already on screen where it was — so Home opened on Continue Watching with the
/// banner scrolled out of sight above it. Scrolling back to the top once it had
/// arrived (`OpeningScroll`, 2026-11-14) never worked on screen. Holding the
/// banner's height from the first frame leaves nothing to undo: nothing above the
/// shelves changes size, so nothing moves.
///
/// "Not chosen yet" is not "nothing to show". Only a spotlight that has answered,
/// with nothing — a library too small to feature — gives the room back.
public enum HeroSpace: Equatable, Sendable {
    /// Titles to show.
    case banner
    /// Still being chosen: the banner's height, empty.
    case reserved
    /// No banner — switched off in Settings, or nothing to feature.
    case none

    public static func resolve(
        hasEntries: Bool, spotlightAnswered: Bool, showsBackdrop: Bool
    ) -> HeroSpace {
        guard showsBackdrop else { return .none }
        if hasEntries { return .banner }
        return spotlightAnswered ? .none : .reserved
    }

    /// Whether the banner, or its room, starts the page. When it does the first
    /// shelf needs no inset of its own; when it does not, the shelf would start
    /// hard against the title bar without one.
    public var occupiesTop: Bool { self != .none }
}
