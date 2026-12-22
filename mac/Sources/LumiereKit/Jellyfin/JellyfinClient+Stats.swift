import Foundation

/// The storage page (level 20): what takes the disk, and what could go.
public struct LibraryStats: Decodable, Sendable {
    public struct Title: Decodable, Sendable, Identifiable, Hashable {
        public let id: String
        public let name: String
        public let type: String
        public let library: String
        public let bytes: Int64
        public let files: Int
        public let played: Int
        public let hours: Double
        public let rating: Double?
        public let year: Int?

        enum CodingKeys: String, CodingKey {
            case id = "Id", name = "Name", type = "Type", library = "Library", bytes = "Bytes"
            case files = "Files", played = "Played", hours = "Hours", rating = "Rating", year = "Year"
        }

        /// Gigabytes for each hour of running time — what a re-encode would win.
        public var gigabytesPerHour: Double? { hours > 0 ? Double(bytes) / 1e9 / hours : nil }
    }

    public struct Library: Decodable, Sendable, Identifiable, Hashable {
        public let name: String
        public let titles: Int
        public let files: Int
        public let bytes: Int64
        public var id: String { name }
        enum CodingKeys: String, CodingKey { case name = "Name", titles = "Titles", files = "Files", bytes = "Bytes" }
    }

    public let bytes: Int64
    public let files: Int
    public let hours: Double
    public let libraries: [Library]
    public let largest: [Title]
    public let lowestRated: [Title]
    public let watched: [Title]
    public let neverWatched: [Title]
    public let heaviest: [Title]

    enum CodingKeys: String, CodingKey {
        case bytes = "Bytes", files = "Files", hours = "Hours", libraries = "Libraries", largest = "Largest"
        case lowestRated = "LowestRated", watched = "Watched", neverWatched = "NeverWatched", heaviest = "Heaviest"
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bytes = try c.decode(Int64.self, forKey: .bytes)
        files = try c.decode(Int.self, forKey: .files)
        hours = try c.decode(Double.self, forKey: .hours)
        // Go writes an empty list as null.
        libraries = try c.decodeIfPresent([Library].self, forKey: .libraries) ?? []
        largest = try c.decodeIfPresent([Title].self, forKey: .largest) ?? []
        lowestRated = try c.decodeIfPresent([Title].self, forKey: .lowestRated) ?? []
        watched = try c.decodeIfPresent([Title].self, forKey: .watched) ?? []
        neverWatched = try c.decodeIfPresent([Title].self, forKey: .neverWatched) ?? []
        heaviest = try c.decodeIfPresent([Title].self, forKey: .heaviest) ?? []
    }
}

public extension JellyfinClient {
    /// One room's storage page. Throws when the server can't answer — never an
    /// empty page that reads as "nothing to free".
    func libraryStats(privateRoom: Bool) async throws -> LibraryStats {
        try await send(LibraryStats.self, path: "Lumiere/Stats", query: Self.themeRoom(privateRoom))
    }
}
