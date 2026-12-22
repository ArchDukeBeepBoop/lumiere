import Foundation

/// What the private room lets the rest of the Mac see. One place, so each
/// surface asks the same question rather than carrying its own copy of it.
///
/// Found on 2026-12-14: opened files went into macOS's Recent Items even with
/// Remember Recent Files off; windows opened after entering could be captured;
/// and the room stayed open through sleep and the lock screen.
public enum RoomExposure {
    /// macOS's Recent Items (the Dock, the Apple menu) and On This Computer's list.
    public static func recordsRecentFile(remembers: Bool, inRoom: Bool) -> Bool {
        remembers && !inRoom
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
