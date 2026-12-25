import Foundation

/// What a show's contact sheet holds: its cover and up to four of its episodes
/// as frames. In the private room nearly every show has one to four episodes, so
/// the card is usually the whole show.
public struct ContactSheet: Sendable, Equatable {
    public let frames: [LibraryEntry]
    /// Episodes the card has no room for.
    public let more: Int

    public static let limit = 4

    /// `episodes`: the whole show, in order. The frames start at the first one not
    /// finished, but always fill the card: a show on its last episode still shows
    /// the ones before it.
    public init(episodes: [LibraryEntry]) {
        let next = episodes.firstIndex { !$0.isPlayed } ?? 0
        let start = min(next, max(0, episodes.count - Self.limit))
        frames = Array(episodes.dropFirst(start).prefix(Self.limit))
        more = episodes.count - frames.count
    }

    /// Two frames to a column.
    public var columns: Int { (frames.count + 1) / 2 }

    /// An odd number of frames leaves room for one more: the story goes there. One
    /// show in four has a single episode (2026-12-25).
    public var hasSpace: Bool { frames.count % 2 == 1 }

    /// The show whose episodes a tile stands for: itself, or the one it belongs to.
    public static func showId(of entry: LibraryEntry) -> String? {
        entry.item.itemType == .series ? entry.id : entry.item.seriesId
    }

    /// Loose videos have a frame for a picture and no cover, so a shelf of them is
    /// drawn as frames: 93 in 100 of theirs are 16:9 (2026-12-25).
    public static func isMostlyVideos(_ entries: [LibraryEntry]) -> Bool {
        entries.filter { $0.item.itemType == .video }.count * 2 > entries.count
    }
}
