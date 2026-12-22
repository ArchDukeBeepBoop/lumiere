import Foundation

/// How the private room looks: its own discreet browser, or the main Home
/// drained of colour as it was before 2026-11-25.
///
/// The room holds a private library. Its Home is built to be
/// plain at a glance: no hero, no
/// Continue Watching on display, covers held back, titles hidden until pointed
/// at, and a way in by studio, genre or a random pick. "Classic" keeps the old
/// look for anyone who wants it, a Settings choice rather than a removal.
public enum RoomLook: String, CaseIterable, Sendable {
    case discreet
    case classic

    public static var current: RoomLook { RoomLook(rawValue: Preference.roomLook.value) ?? .discreet }

    /// Whether Home is drawn as the room's own browser.
    public static func usesRoomHome(inRoom: Bool, look: RoomLook) -> Bool {
        inRoom && look == .discreet
    }

    /// Whether a poster shows its title and line. Hidden only in the room's
    /// own look with the setting on, and always shown while pointed at.
    public static func showsTitle(inRoom: Bool, look: RoomLook, hidesTitles: Bool, isHovering: Bool) -> Bool {
        isHovering || !(inRoom && look == .discreet && hidesTitles)
    }

    /// Whether the system-wide hide key is held. Only while the room is open,
    /// so ⌃⌘H is never taken from other apps the rest of the time.
    /// Whether macOS's Now Playing (Control Center, the menu bar, headphone and
    /// lock-screen controls) is told only "Lumiere", no title and no picture.
    /// Those surfaces outlive the window: ⌃⌘H hid the room and Control Center
    /// still named what was playing, with its poster.
    public static func masksNowPlaying(inRoom: Bool, enabled: Bool) -> Bool {
        inRoom && enabled
    }

    public static func holdsGlobalHideKey(inRoom: Bool, enabled: Bool) -> Bool {
        inRoom && enabled
    }

    /// The ways in shown as chips: the most-stocked first, ties by name, and
    /// never one with nothing behind it.
    public static func chips(_ tallies: [GenreTally], limit: Int = 14) -> [GenreTally] {
        Array(tallies.filter { $0.count > 0 }
            .sorted { $0.count != $1.count ? $0.count > $1.count : $0.name < $1.name }
            .prefix(limit))
    }
}

/// What the room's Home is showing: what was added last, what you are partway
/// through, or one of the room's libraries on its own.
///
/// Recent first and the default. Continue Watching is a filter you choose, not
/// what the room opens on — what you were in the middle of is the last thing
/// that should greet a glance at the screen.
public enum RoomFilter: Hashable, Sendable {
    case recent
    case continueWatching
    /// The room's collections, in one place: they were reachable only inside
    /// each library's own Collections tab.
    case collections
    /// The room's own playlists (imported from VLC, or made there), which live
    /// in its libraries and are never listed in Playlists outside.
    case playlists
    case library(id: String, name: String)

    public static let initial = RoomFilter.recent

    public static func options(libraries: [(id: String, name: String)]) -> [RoomFilter] {
        [.recent, .continueWatching, .collections, .playlists] + libraries.map { .library(id: $0.id, name: $0.name) }
    }

    public var title: String {
        switch self {
        case .recent: return "Recent"
        case .continueWatching: return "Continue Watching"
        case .collections: return "Collections"
        case .playlists: return "Playlists"
        case .library(_, let name): return name
        }
    }

    /// The library the studio and genre chips are counted in; nil is the whole room.
    public var libraryId: String? {
        if case .library(let id, _) = self { return id }
        return nil
    }
}
