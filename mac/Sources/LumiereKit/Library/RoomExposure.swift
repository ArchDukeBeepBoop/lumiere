import Foundation

/// What the private room lets the rest of the Mac see. One place, so each
/// surface asks the same question rather than carrying its own copy of it.
///
/// Found on 2026-12-14: opened files went into macOS's Recent Items even with
/// Remember Recent Files off; windows opened after entering could be captured;
/// and the room stayed open through sleep and the lock screen.
public enum RoomExposure {
    /// macOS's Recent Items (the Dock, the Apple menu) and On This Computer's list.
    /// `mayName`: a private library's file can be opened from Finder with the room
    /// closed, and its name is no less private for that. See `PrivateFiles`.
    public static func recordsRecentFile(remembers: Bool, inRoom: Bool, mayName: Bool) -> Bool {
        remembers && !inRoom && mayName
    }

    /// A saved still's name. It lies in Pictures, for anyone to see, so one from a private
    /// film says when it was taken and nothing else.
    public static func stillName(title: String, moment: String, isPrivate: Bool, now: Date, zone: TimeZone = .current) -> String {
        guard isPrivate || title.isEmpty else {
            return "\(title.replacingOccurrences(of: "/", with: "-")) \(moment.replacingOccurrences(of: ":", with: ".")).png"
        }
        let day = DateFormatter()
        day.locale = Locale(identifier: "en_US_POSIX")
        day.timeZone = zone
        day.dateFormat = "yyyy-MM-dd HH.mm.ss"
        return "Lumiere \(day.string(from: now)).png"
    }

    /// The room open too long with nobody at Lumiere. A film running in it is
    /// somebody watching: closing the room then would stop it.
    public static func closesWhenIdle(inRoom: Bool, minutes: Int, away: TimeInterval, isPlaying: Bool) -> Bool {
        inRoom && !isPlaying && minutes >= 0 && away >= Double(minutes) * 60
    }

    /// Every window while the room is open, not only those open on the way in.
    public static func blocksCapture(inRoom: Bool, preference: Bool) -> Bool {
        inRoom && preference
    }

    /// The Mac sleeping or locking its screen is leaving it: the room closes.
    public static func closesOnLock(inRoom: Bool, preference: Bool) -> Bool {
        inRoom && preference
    }
}

/// The app's appearance while the room wears its own, and the one put back after.
///
/// Read before it is changed, always: reading the current one after setting the room's
/// dark left the whole app dark, first on leaving (fixed in November) and then for
/// anyone changing the room's colours in Settings from outside it (2026-12-27).
public struct BorrowedAppearance<Appearance> {
    private var isBorrowed = false
    private var own: Appearance?

    public init() {}

    /// What the app should wear now. `current` is what it wears; nil follows the Mac.
    public mutating func next(current: Appearance?, room: Appearance?, inRoom: Bool) -> Appearance? {
        if inRoom {
            if !isBorrowed { own = current; isBorrowed = true }
            return room
        }
        defer { isBorrowed = false; own = nil }
        return isBorrowed ? own : current
    }
}
