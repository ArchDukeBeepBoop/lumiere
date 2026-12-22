import Foundation

/// Whether the database is answering for the room a screen is drawing.
///
/// Switching rooms tells the database and the screens at different moments. A
/// read made in between answered for the old room: the room's Home showed the
/// regular Continue Watching (76) and Next Up (97) — content from both rooms on
/// one screen (2026-12-07). The switch now tells the database first, and every
/// home read checks this before it draws, so no other order can mix them again.
public enum RoomScope {
    public static func matches(inRoom: Bool, databaseRoom: Set<String>) -> Bool {
        inRoom == !databaseRoom.isEmpty
    }
}
