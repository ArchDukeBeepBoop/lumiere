import Foundation

/// Lumiere Server's music routes, and an artist's own work.
extension JellyfinClient {
    func musicShelf(parentId: String, kind: MusicShelfKind, limit: Int) async throws -> ItemsResponse {
        try await send(ItemsResponse.self, path: "Lumiere/Music/Shelf", query: [
            URLQueryItem(name: "ParentId", value: parentId),
            URLQueryItem(name: "Kind", value: kind.rawValue),
            URLQueryItem(name: "Limit", value: String(limit)),
        ])
    }

    /// The last hundred to leave out are enough, and keep the address short.
    func musicRadio(parentId: String, station: MusicStation, excluding ids: [String], limit: Int) async throws -> ItemsResponse {
        try await send(ItemsResponse.self, path: "Lumiere/Music/Radio", query: [
            URLQueryItem(name: "ParentId", value: parentId), station.query,
            URLQueryItem(name: "Exclude", value: ids.suffix(100).joined(separator: ",")),
            URLQueryItem(name: "Limit", value: String(limit)),
        ])
    }

    /// A track's level in LUFS, or nil when it isn't known.
    public func loudness(itemId: String) async -> Double? {
        struct Answer: Decodable, Sendable { let Lufs: Double }
        return try? await send(Answer.self, path: "Lumiere/Items/\(itemId)/Loudness").Lufs
    }

    /// An artist's albums or tracks: their own, and those they appear on.
    func works(artistId: String, types: [JellyfinItem.ItemType], sortBy: [String],
               sortOrder: SortOrder = .ascending, limit: Int) async throws -> ItemsResponse {
        try await send(ItemsResponse.self, path: "Items", query: [
            URLQueryItem(name: "userId", value: session.userId),
            URLQueryItem(name: "Recursive", value: "true"),
            URLQueryItem(name: "ArtistIds", value: artistId),
            URLQueryItem(name: "IncludeItemTypes", value: types.map(\.rawValue).joined(separator: ",")),
            URLQueryItem(name: "SortBy", value: sortBy.joined(separator: ",")),
            URLQueryItem(name: "SortOrder", value: sortOrder.rawValue),
            URLQueryItem(name: "Limit", value: String(limit)),
            URLQueryItem(name: "Fields", value: FieldSet.list.value),
        ])
    }
}
