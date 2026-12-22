import Foundation

/// Where a playback position is saved, and when.
///
/// Two bugs lived in this decision before it was a function. A file opened from
/// Finder never set the "started" flag, so nothing saved its place at all; and a
/// stop asked the server first, so a sleeping server could hold the local save
/// for a minute and lose it on quit. Pure, so both are pinned by tests.
public enum PlaybackSave {
    public struct Plan: Equatable, Sendable {
        /// Write the position to this Mac's cache.
        public let local: Bool
        /// Report it to the server — after the local write, never before.
        public let server: Bool

        public init(local: Bool, server: Bool) {
            self.local = local
            self.server = server
        }
    }

    /// - Parameters:
    ///   - started: whether playback has begun (the player's `didStart`).
    ///   - itemId: what is playing; a file on this Mac has no server half.
    ///   - mediaSourceId: the server's source, without which there is nothing to
    ///     report against.
    public static func plan(started: Bool, itemId: String, mediaSourceId: String?) -> Plan {
        guard started else { return Plan(local: false, server: false) }
        let server = !LocalLibrary.isLocal(itemId: itemId) && mediaSourceId != nil
        return Plan(local: true, server: server)
    }
}

/// Which track the player marks as chosen.
///
/// Before this, only a track picked by hand was ticked, so a file with one audio
/// and one subtitle language showed neither ticked — the engine was playing them,
/// and the player did not know. What the engine reports wins where nothing was
/// picked; a pick by hand is never overridden.
public enum TrackSelection {
    public static func seeded<Track>(
        current: Int?, tracks: [Track], id: (Track) -> Int, isSelected: (Track) -> Bool
    ) -> Int? {
        current ?? tracks.first(where: isSelected).map(id)
    }
}
