import Foundation

/// A show whose next `count` episodes are kept on this Mac.
public struct KeptShow: Codable, Sendable, Identifiable, Equatable {
    public static let counts = [0, 2, 3, 5, 10]

    public let id: String
    public var count: Int
    /// The episodes that came by themselves. Only these go by themselves.
    public var saved: Set<String>

    public init(id: String, count: Int, saved: Set<String> = []) {
        self.id = id
        self.count = count
        self.saved = saved
    }

    /// The episodes to watch next: from the one part way through, or else from after the last one watched. Never a special.
    public static func upcoming(_ episodes: [JellyfinItem], count: Int) -> [JellyfinItem] {
        let run = episodes.filter { $0.parentIndexNumber != 0 }
        let isPlayed: (JellyfinItem) -> Bool = { $0.userData?.played == true }
        let under = run.indices.filter { !isPlayed(run[$0]) && (run[$0].userData?.playbackPositionTicks ?? 0) > 0 }
            .max { (run[$0].userData?.lastPlayedDate ?? .distantPast) < (run[$1].userData?.lastPlayedDate ?? .distantPast) }
        let from = under ?? (run.lastIndex(where: isPlayed).map { $0 + 1 } ?? 0)
        return Array(run.dropFirst(from).filter { !isPlayed($0) }.prefix(count))
    }

    /// What is to be fetched, and which of its own have had their turn. One the server doesn't list isn't taken for watched.
    public func plan(_ episodes: [JellyfinItem], here: Set<String>) -> (fetch: [String], drop: [String]) {
        let next = Self.upcoming(episodes, count: count).map(\.id)
        let watched = Set(episodes.filter { $0.userData?.played == true }.map(\.id))
        return (next.filter { !here.contains($0) },
                saved.filter { here.contains($0) && watched.contains($0) && !next.contains($0) }.sorted())
    }
}

/// The shows kept, by their ids. Each room has its own.
public enum KeptShows {
    public static let storageKey = "keptShows"

    public static func all(in defaults: UserDefaults = .standard) -> [KeptShow] {
        defaults.data(forKey: storageKey).flatMap { try? JSONDecoder().decode([KeptShow].self, from: $0) } ?? []
    }

    public static func count(_ id: String, in defaults: UserDefaults = .standard) -> Int {
        all(in: defaults).first { $0.id == id }?.count ?? 0
    }

    /// Stopped by a count of nothing.
    public static func keep(_ show: KeptShow, in defaults: UserDefaults = .standard) {
        var shows = all(in: defaults).filter { $0.id != show.id }
        if show.count > 0 { shows.append(show) }
        guard !shows.isEmpty else { return defaults.removeObject(forKey: storageKey) }
        defaults.set(try? JSONEncoder().encode(shows), forKey: storageKey)
    }
}
