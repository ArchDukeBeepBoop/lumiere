import Foundation

private struct PlaylistCreationResult: Decodable {
    let id: String
    enum CodingKeys: String, CodingKey { case id = "Id" }
}

/// Playlists, server-side.
///
/// Separate from collections despite the surface similarity, because they answer
/// different questions: a collection is "these things belong together", a playlist
/// is "play these, in this order". Jellyfin models them as different endpoints with
/// different semantics — a playlist has a media type and preserves order — so they
/// stay apart here rather than being forced through one abstraction.
public extension JellyfinClient {

    /// Creates a playlist and returns its id.
    ///
    /// `mediaType` matters: a playlist created without one accepts anything, which
    /// makes it invisible to the Music section it was created from. `inRoom`: see
    /// `createCollection`.
    func createPlaylist(
        name: String,
        itemIds: [String] = [],
        mediaType: String = "Audio",
        inRoom: Bool = false
    ) async throws -> String {
        var query = [
            URLQueryItem(name: "Name", value: name),
            URLQueryItem(name: "userId", value: session.userId),
            URLQueryItem(name: "mediaType", value: mediaType),
        ] + Self.roomQuery(inRoom)
        if !itemIds.isEmpty {
            query.append(URLQueryItem(name: "Ids", value: itemIds.joined(separator: ",")))
        }
        let result = try await send(
            PlaylistCreationResult.self, path: "Playlists", method: "POST", query: query
        )
        return result.id
    }

    func addToPlaylist(playlistId: String, itemIds: [String]) async throws {
        guard !itemIds.isEmpty else { return }
        try await sendVoid(
            path: "Playlists/\(playlistId)/Items",
            method: "POST",
            query: [
                URLQueryItem(name: "Ids", value: itemIds.joined(separator: ",")),
                URLQueryItem(name: "userId", value: session.userId),
            ]
        )
    }

    /// Removes by *entry* id, not item id.
    ///
    /// A playlist can hold the same track twice, so Jellyfin identifies each row by
    /// its own PlaylistItemId. Passing the track's id would be ambiguous, and the
    /// server would remove whichever copy it found first.
    func removeFromPlaylist(playlistId: String, entryIds: [String]) async throws {
        guard !entryIds.isEmpty else { return }
        try await sendVoid(
            path: "Playlists/\(playlistId)/Items",
            method: "DELETE",
            query: [URLQueryItem(name: "EntryIds", value: entryIds.joined(separator: ","))]
        )
    }

    /// A playlist's rows, in playlist order, each carrying its own `PlaylistItemId`.
    ///
    /// `/Playlists/{id}/Items` rather than the generic `/Items?ParentId=`: only this
    /// endpoint returns the entry ids, and without one a row cannot be removed —
    /// which is the whole reason an edit mode needs a fetch of its own.
    func playlistItems(
        playlistId: String, startIndex: Int = 0, limit: Int = 500
    ) async throws -> ItemsResponse {
        try await send(
            ItemsResponse.self,
            path: "Playlists/\(playlistId)/Items",
            query: [
                URLQueryItem(name: "userId", value: session.userId),
                URLQueryItem(name: "StartIndex", value: String(startIndex)),
                URLQueryItem(name: "Limit", value: String(limit)),
                URLQueryItem(name: "EnableTotalRecordCount", value: "true"),
                URLQueryItem(name: "Fields", value: FieldSet.list.value),
                URLQueryItem(name: "EnableImageTypes", value: "Primary,Backdrop,Thumb"),
            ]
        )
    }

    /// Every playlist the user has, for pickers.
    func playlists(mediaType: String? = nil) async throws -> [JellyfinItem] {
        var query = [
            URLQueryItem(name: "userId", value: session.userId),
            URLQueryItem(name: "IncludeItemTypes", value: "Playlist"),
            URLQueryItem(name: "Recursive", value: "true"),
            URLQueryItem(name: "SortBy", value: "SortName"),
            URLQueryItem(name: "Fields", value: FieldSet.list.value),
            URLQueryItem(name: "EnableImageTypes", value: "Primary,Backdrop,Thumb"),
        ]
        if let mediaType {
            query.append(URLQueryItem(name: "MediaTypes", value: mediaType))
        }
        let response = try await send(ItemsResponse.self, path: "Items", query: query)
        return response.items
    }
}

/// What a VLC playlist import kept and left out. See `VLCPlaylist`.
public struct PlaylistImportResult: Decodable, Sendable, Equatable {
    public let id: String?
    public let added: Int
    public let notInLibrary: Int
    public let otherRoom: Int
    enum CodingKeys: String, CodingKey {
        case id = "Id", added = "Added", notInLibrary = "NotInLibrary", otherRoom = "OtherRoom"
    }

    /// The sentence the app shows. Counts only: what the other room holds is
    /// never named, here or anywhere.
    public func summary(name: String) -> String {
        var parts: [String] = []
        if notInLibrary > 0 { parts.append("\(notInLibrary) not in your library") }
        if otherRoom > 0 { parts.append("\(otherRoom) left out because \(otherRoom == 1 ? "it belongs" : "they belong") to the other room") }
        let skipped = parts.isEmpty ? "" : " Skipped " + parts.joined(separator: ", ") + "."
        guard added > 0 else { return "Nothing in “\(name)” matched this room’s titles.\(skipped)" }
        return "Imported “\(name)”: \(added) title\(added == 1 ? "" : "s").\(skipped)"
    }
}

public extension JellyfinClient {
    /// Saves a VLC playlist as a playlist of the library's own titles; in the
    /// room it takes only the room's titles and stays there (server level 15).
    func importPlaylist(name: String, files: [URL], room: Bool) async throws -> PlaylistImportResult {
        let body = try JSONSerialization.data(withJSONObject: [
            "Name": name, "Entries": files.map(VLCPlaylist.pathCandidates),
        ])
        do {
            return try await send(PlaylistImportResult.self, path: "Lumiere/Playlists/Import", method: "POST",
                                  query: Self.roomQuery(room), body: body)
        } catch JellyfinError.httpError(let status, let text) where status == 422 {
            // Nothing matched is an answer with counts, not a failure.
            if let data = text?.data(using: .utf8),
               let result = try? JSONDecoder().decode(PlaylistImportResult.self, from: data) { return result }
            throw JellyfinError.httpError(status: status, body: text)
        }
    }

    /// The private room's own playlists, which live in its libraries.
    func roomPlaylists() async throws -> [JellyfinItem] {
        try await send(ItemsResponse.self, path: "Lumiere/Playlists", query: Self.roomQuery(true)).items
    }
}
