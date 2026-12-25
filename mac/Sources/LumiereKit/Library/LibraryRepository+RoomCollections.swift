import Foundation

public extension LibraryRepository {
    /// The private room's own collections, newest first, for its Home. Empty
    /// with the room closed: they live inside a private library, and the other
    /// Home has the Collections library's shelf.
    func roomCollections(limit: Int = 500) async throws -> [LibraryEntry] {
        guard !roomLibraryIds.isEmpty else { return [] }
        return try await entries(types: [.boxSet], sort: .dateAdded, descending: true, limit: limit)
    }
}
