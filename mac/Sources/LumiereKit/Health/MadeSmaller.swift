import Foundation

/// What making videos smaller has freed in one room, and what would free the most next (level 30).
public struct MadeSmaller: Decodable, Sendable {
    public struct Video: Decodable, Sendable, Identifiable, Equatable {
        public let id, name, path, library, at: String
        public let show: String?
        public let season, episode: Int?
        public let was, now: Int64
        public let seconds: Double

        enum CodingKeys: String, CodingKey {
            case id = "Id", name = "Name", path = "Path", library = "Library", at = "At", show = "Show"
            case season = "Season", episode = "Episode", was = "Was", now = "Now", seconds = "Seconds"
        }

        public init(id: String, name: String, show: String? = nil, season: Int? = nil, episode: Int? = nil, path: String = "",
                    library: String = "", was: Int64, now: Int64, at: String, seconds: Double = 0) {
            (self.id, self.name, self.show, self.season, self.episode) = (id, name, show, season, episode)
            (self.path, self.library, self.was, self.now, self.at, self.seconds) = (path, library, was, now, at, seconds)
        }

        public var date: Date? { try? Date(at, strategy: .iso8601) }
        /// "S1 E4 · The Bridge", or the name alone.
        public var title: String {
            guard show != nil, let episode, episode > 0 else { return name }
            return (season.map { "S\($0) " } ?? "") + "E\(episode) · " + name
        }
    }

    /// A film or show, with what it takes now and is likely to give back.
    public struct Next: Decodable, Sendable, Identifiable, Equatable {
        public let id, name, type, library: String
        public let files: Int
        public let bytes, frees: Int64

        enum CodingKeys: String, CodingKey {
            case id = "Id", name = "Name", type = "Type", library = "Library", files = "Files", bytes = "Bytes", frees = "Frees"
        }
    }

    /// The videos of one show, or one film.
    public struct Group: Identifiable, Equatable, Sendable {
        public let id, name: String
        public let isShow: Bool
        public let videos: [Video]
        public var was: Int64 { videos.reduce(0) { $0 + $1.was } }
        public var now: Int64 { videos.reduce(0) { $0 + $1.now } }
    }

    public let freed: Int64
    public let videos: Int
    public var made: [Video]
    public var next: [Next]

    enum CodingKeys: String, CodingKey { case freed = "Freed", videos = "Videos", made = "Made", next = "Next" }

    public static let week: TimeInterval = 7 * 86_400

    /// The ones made since a moment, or all of them, each show's together. The show changed last comes first.
    public func groups(since: Date? = nil) -> [Group] {
        var order: [String] = [], members: [String: [Video]] = [:]
        for video in made {
            if let since, (video.date ?? .distantPast) < since { continue }
            let key = video.show.map { "show:\(video.library):\($0)" } ?? video.id
            if members[key] == nil { order.append(key) }
            members[key, default: []].append(video)
        }
        return order.map { key in
            let videos = members[key] ?? []
            return Group(id: key, name: videos.first?.show ?? videos.first?.name ?? "", isShow: videos.first?.show != nil, videos: videos)
        }
    }

    /// Only names of libraries that may be named here; what was freed holds no names.
    public func naming(_ mayName: (String) -> Bool) -> MadeSmaller {
        var kept = self
        kept.made.removeAll { !mayName($0.library) }
        kept.next.removeAll { !mayName($0.library) }
        return kept
    }

    /// "About 575 GB more could be freed", from everything in `next`.
    public var stillToFree: Int64 { next.reduce(0) { $0 + $1.frees } }
}

public extension JellyfinClient {
    /// Throws when the server can't answer: that is not "nothing was freed".
    func madeSmaller(privateRoom: Bool) async throws -> MadeSmaller {
        try await send(MadeSmaller.self, path: "Lumiere/Smaller", query: Self.themeRoom(privateRoom))
    }
}

public extension MadeSmaller {
    /// For the demo library, which has no server.
    static var demo: MadeSmaller {
        let at = Date().addingTimeInterval(-86_400).formatted(.iso8601)
        let made = (1...8).map {
            Video(id: "demo-smaller-\($0)", name: "Part \($0)", show: "Marble Hall", season: 1, episode: $0,
                  was: 1_400_000_000 + Int64($0) * 9_000_000, now: 510_000_000 + Int64($0) * 4_000_000, at: at, seconds: 2_600)
        } + [Video(id: "demo-smaller-film", name: "Harbour Lights", was: 8_100_000_000, now: 3_300_000_000, at: at, seconds: 6_900)]
        return MadeSmaller(freed: made.reduce(0) { $0 + $1.was - $1.now }, videos: made.count, made: made, next: [
            .init(id: "demo-next-1", name: "The Long Orchard", type: "Series", library: "", files: 48, bytes: 91_000_000_000, frees: 52_000_000_000),
            .init(id: "demo-next-2", name: "Night Ferry", type: "Movie", library: "", files: 1, bytes: 14_000_000_000, frees: 8_000_000_000),
        ])
    }
}
