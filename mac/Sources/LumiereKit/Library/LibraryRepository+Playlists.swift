import Foundation
import GRDB

public extension LibraryRepository {

    /// Playlists, for a picker. Audio-only by default, since the music side is
    /// where adding to one is offered.
    func audioPlaylists() async throws -> [LibraryEntry] {
        var fetched = try await client.playlists(mediaType: "Audio")
        // Each room offers its own: the room's playlists are never offered
        // outside it, and only they are offered inside.
        let room = Set((try await client.roomPlaylists()).map(\.id))
        let inRoom = self.inRoom
        fetched = fetched.filter { room.contains($0.id) == inRoom }
        try await cache(items: fetched)
        return try await entriesById(fetched.map(\.id))
    }

    @discardableResult
    func createPlaylist(name: String, itemIds: [String] = []) async throws -> String {
        try await client.createPlaylist(name: name, itemIds: itemIds, inRoom: inRoom)
    }

    func addToPlaylist(playlistId: String, itemIds: [String]) async throws {
        try await client.addToPlaylist(playlistId: playlistId, itemIds: itemIds)
    }

    /// Deletes a playlist, leaving every track in it alone.
    ///
    /// The cached row goes with it. Music is never synced, so the playlist list is
    /// read live and would correct itself — but a playlist that was opened once is
    /// in the cache, and leaving it there means it reappears in pickers offering to
    /// add tracks to something that no longer exists.
    func deletePlaylist(id: String) async throws {
        try await client.deleteItem(id: id)
        try await database.writer.write { db in
            _ = try ItemRecord.deleteOne(db, key: id)
            _ = try UserDataRecord.deleteOne(db, key: id)
        }
    }

    func removeFromPlaylist(playlistId: String, entryIds: [String]) async throws {
        try await client.removeFromPlaylist(playlistId: playlistId, entryIds: entryIds)
    }

}

public extension LibraryRepository {
    /// A playlist's contents, in its order, as cached entries — for playing it.
    func playlistEntries(id: String) async throws -> [LibraryEntry] {
        let fetched = try await client.playlistItems(playlistId: id).items
        try await cache(items: fetched)
        let byId = Dictionary(try await entriesById(fetched.map(\.id)).map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return await visible(fetched.compactMap { byId[$0.id] })
    }
}
