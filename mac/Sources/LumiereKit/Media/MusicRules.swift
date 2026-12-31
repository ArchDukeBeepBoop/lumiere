import Foundation

/// When a song counts as played: half of it heard, or four minutes of a long
/// one. Only a song left to its very end used to count, so skipping the last
/// ten seconds meant it never happened.
public enum MusicPlayRule {
    public static func counts(heard: Double, duration: Double) -> Bool {
        duration > 0 && heard >= min(duration / 2, 240)
    }
}

/// Where the queue is. macOS goes past a song that will not load without saying so, and a
/// count of the songs that ended was then one title behind what was heard.
public enum QueuePlace {
    /// The place of the song the player has, looked for from `current` on. Nil where the
    /// queue is there already, or no longer holds it.
    public static func moved(to playing: String, in ids: [String], from current: Int) -> Int? {
        guard ids.indices.contains(current), ids[current] != playing else { return nil }
        return ids[current...].firstIndex(of: playing)
    }
}

/// Music that plays without moving on: its data ran out, or never came. It goes on by itself
/// once the data is back. After a while that is said, and after two minutes it is paused, or it
/// would start again when nobody expects it. Counted in looks, for the clock goes on while the
/// Mac sleeps.
public struct StuckSong {
    public enum Step: Equatable, Sendable { case say, pause }

    /// Seconds between looks.
    public static let interval = 2.0
    private var position: Double?
    private var looks = 0

    public init() {}

    public mutating func look(at position: Double) -> Step? {
        guard position == self.position else {
            self.position = position
            looks = 0
            return nil
        }
        looks += 1
        return looks == 4 ? .say : looks == 60 ? .pause : nil
    }
}

/// Artists' names as songs credit them.
public enum MusicNames {
    /// "A feat. B" is A's. The server's rule: `leadArtist`.
    public static func lead(_ name: String) -> String {
        guard let guest = name.range(of: #"\s+[\(\[]?(feat\.?|ft\.?|featuring)\s"#,
                                     options: [.regularExpression, .caseInsensitive]) else { return name }
        return String(name[..<guest.lowerBound])
    }
}

/// How far a song is turned down to match the rest.
public enum Loudness {
    /// The level the music services play at, in LUFS.
    public static let target = -14.0

    /// The gain for a song this loud, 0…1. Only ever down: turning a quiet song
    /// up past its peak would clip it. Unmeasured is left alone.
    public static func gain(lufs: Double?) -> Float {
        guard let lufs, lufs > target else { return 1 }
        return Float(pow(10, (target - lufs) / 20))
    }
}

/// What a radio station is built from.
public enum MusicStation: Hashable, Sendable {
    /// A track, an album or an artist.
    case item(String)
    case genre(String)
    case decade(Int)
    /// What you've played and starred.
    case you
    case unplayed
    case library

    var query: URLQueryItem {
        switch self {
        case .item(let id): return URLQueryItem(name: "Seed", value: id)
        case .genre(let name): return URLQueryItem(name: "Genre", value: name)
        case .decade(let year): return URLQueryItem(name: "Decade", value: String(year))
        case .you: return URLQueryItem(name: "Station", value: "you")
        case .unplayed: return URLQueryItem(name: "Station", value: "unplayed")
        case .library: return URLQueryItem(name: "Station", value: "library")
        }
    }
}

/// The rows of the Music page. The names are the server's.
public enum MusicShelfKind: String, Sendable, CaseIterable {
    case topAlbums, topSongs, played, added, rediscover
}

/// The queue as it is kept between launches: ids, where in them, and how far in.
public struct MusicQueueMemory: Codable, Equatable, Sendable {
    public var ids: [String]
    public var index: Int
    public var position: Double

    static let limit = 200

    /// Nil for an empty queue. A long one keeps the part around the song playing.
    public init?(ids: [String], index: Int, position: Double) {
        guard ids.indices.contains(index) else { return nil }
        let start = max(0, min(index - 20, ids.count - Self.limit))
        self.ids = Array(ids[start..<min(ids.count, start + Self.limit)])
        self.index = index - start
        self.position = position
    }

    /// The queue again from the songs still in the library, or nil when the one
    /// that was playing isn't.
    public func restored<Song>(from songs: [Song], id: (Song) -> String) -> (songs: [Song], index: Int)? {
        let found = Dictionary(songs.map { (id($0), $0) }, uniquingKeysWith: { first, _ in first })
        guard ids.indices.contains(index), found[ids[index]] != nil else { return nil }
        let before = ids[..<index].filter { found[$0] != nil }.count
        return (ids.compactMap { found[$0] }, before)
    }
}

public extension ItemRecord {
    /// Whether an album is this artist's own rather than one they appear on.
    func isAlbum(by artist: String) -> Bool {
        guard let albumArtist else { return false }
        return albumArtist.compare(artist, options: [.caseInsensitive, .diacriticInsensitive]) == .orderedSame
            || albumArtist.lowercased().hasPrefix(artist.lowercased() + " feat")
    }
}
