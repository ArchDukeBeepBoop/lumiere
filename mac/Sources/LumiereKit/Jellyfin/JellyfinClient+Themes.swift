import Foundation

/// A theme collection on Lumiere's server: films and shows gathered by what
/// they are about, from the movie database's keywords.
public struct CollectionTheme: Codable, Sendable, Identifiable, Hashable {
    public var slug: String
    public var name: String
    public var keywords: [String]
    public var genres: [String]?
    public var enabled: Bool
    public var custom: Bool
    /// Also matches titles whose name holds a keyword as whole words (level 18).
    public var matchNames: Bool
    public var count: Int?
    /// A built-in that ranks rather than matches keywords — "binge",
    /// "openings" (level 20). Nil for every keyword theme.
    public var rule: String?

    public var id: String { slug.isEmpty ? name : slug }

    public init(name: String, keywords: [String], matchNames: Bool = false) {
        self.slug = ""
        self.name = name
        self.keywords = keywords
        self.genres = nil
        self.enabled = true
        self.custom = true
        self.matchNames = matchNames
        self.count = nil
        self.rule = nil
    }

    public init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        slug = try c.decode(String.self, forKey: .slug)
        name = try c.decode(String.self, forKey: .name)
        keywords = try c.decodeIfPresent([String].self, forKey: .keywords) ?? []
        genres = try c.decodeIfPresent([String].self, forKey: .genres)
        enabled = try c.decode(Bool.self, forKey: .enabled)
        custom = try c.decodeIfPresent(Bool.self, forKey: .custom) ?? false
        matchNames = try c.decodeIfPresent(Bool.self, forKey: .matchNames) ?? false
        count = try c.decodeIfPresent(Int.self, forKey: .count)
        rule = try c.decodeIfPresent(String.self, forKey: .rule)
    }

    enum CodingKeys: String, CodingKey {
        case slug = "Slug", name = "Name", keywords = "Keywords", genres = "Genres"
        case enabled = "Enabled", custom = "Custom", matchNames = "MatchNames", count = "Count", rule = "Rule"
    }
}

public extension CollectionTheme {
    /// What a ranked built-in is ranked by, for its line in Settings.
    var ruleSummary: String? {
        switch rule {
        case "binge": "6–26 episodes, finished, rated 7.5+"
        case "openings": "anime ranked by AniList popularity"
        default: nil
        }
    }
}

public extension JellyfinClient {
    private struct ThemeList: Codable, Sendable {
        var themes: [CollectionTheme]
        enum CodingKeys: String, CodingKey { case themes = "Themes" }
    }

    /// One room's themes: each room keeps its own list (level 18).
    func collectionThemes(privateRoom: Bool) async throws -> [CollectionTheme] {
        try await send(ThemeList.self, path: "Lumiere/Collections/Themes",
                       query: Self.themeRoom(privateRoom)).themes
    }

    /// Saves one room's whole list and builds its collections at once.
    func saveCollectionThemes(_ themes: [CollectionTheme], privateRoom: Bool) async throws {
        let body = try JSONEncoder().encode(ThemeList(themes: themes))
        _ = try await sendData(path: "Lumiere/Collections/Themes", method: "POST",
                               query: Self.themeRoom(privateRoom), body: body)
    }

    static func themeRoom(_ privateRoom: Bool) -> [URLQueryItem] {
        privateRoom ? [URLQueryItem(name: "private", value: "1")] : []
    }

}

public extension JellyfinClient {
    private struct CollectionIds: Codable, Sendable {
        var ids: [String]
        enum CodingKeys: String, CodingKey { case ids = "Ids" }
    }

    /// The collections holding a title, franchises first, theme collections left
    /// out (server level 11). The cache cannot answer this: it records a show's
    /// library as its parent, never a collection.
    func collectionsContaining(_ itemId: String) async throws -> [String] {
        try await send(CollectionIds.self, path: "Lumiere/Items/\(itemId)/Collections").ids
    }
}
