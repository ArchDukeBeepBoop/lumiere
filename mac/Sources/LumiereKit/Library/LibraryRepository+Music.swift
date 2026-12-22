import Foundation

/// The Music pages' questions. Each throws when the server doesn't answer, so
/// a page can tell that from having nothing.
public extension LibraryRepository {
    func musicShelf(_ kind: MusicShelfKind, libraryId: String, limit: Int = 20) async throws -> [LibraryEntry] {
        try await page(from: client.musicShelf(parentId: libraryId, kind: kind, limit: limit)).entries
    }

    func musicRadio(_ station: MusicStation, libraryId: String, excluding ids: [String] = [],
                    limit: Int = 50) async throws -> [LibraryEntry] {
        try await page(from: client.musicRadio(parentId: libraryId, station: station, excluding: ids, limit: limit)).entries
    }

    /// An album's tracks, in the order of its discs.
    func albumTracks(_ albumId: String) async throws -> [LibraryEntry] {
        try await page(from: client.items(
            parentId: albumId, types: [.audio], recursive: true,
            sortBy: ["ParentIndexNumber", "IndexNumber", "SortName"], limit: 500)).entries
    }

    /// An artist's albums, newest first, with those they only appear on.
    func artistAlbums(_ artistId: String) async throws -> [LibraryEntry] {
        try await page(from: client.works(artistId: artistId, types: [.musicAlbum],
                                          sortBy: ["ProductionYear", "SortName"], sortOrder: .descending,
                                          limit: 300)).entries
    }

    /// An artist's songs, most played first.
    func artistTopSongs(_ artistId: String, limit: Int = 10) async throws -> [LibraryEntry] {
        try await page(from: client.works(artistId: artistId, types: [.audio],
                                          sortBy: ["PlayCount", "DatePlayed", "ProductionYear"], sortOrder: .descending,
                                          limit: limit)).entries
    }

    /// Everything an artist is on, album by album.
    func artistTracks(_ artistId: String) async throws -> [LibraryEntry] {
        try await page(from: client.works(artistId: artistId, types: [.audio],
                                          sortBy: ["ProductionYear", "Album", "ParentIndexNumber", "IndexNumber"],
                                          limit: 500)).entries
    }

    /// The artist of this name, for a name printed beside a song.
    func musicArtist(named name: String, libraryId: String) async throws -> MusicCard? {
        // "A feat. B" is filed under A.
        for wanted in Set([name, MusicNames.lead(name)]).sorted(by: { $0.count > $1.count }) {
            let found = try await client.artists(parentId: libraryId, limit: 50, searchTerm: wanted).items
            if let artist = found.first(where: { $0.name.caseInsensitiveCompare(wanted) == .orderedSame }) {
                return MusicCard(artist)
            }
        }
        return nil
    }

    /// Songs by id, in the order given; the ones gone or hidden are left out.
    func songs(ids: [String]) async throws -> [LibraryEntry] {
        guard !ids.isEmpty else { return [] }
        let entries = try await page(from: client.items(types: [.audio], limit: ids.count, ids: ids)).entries
        let found = Dictionary(entries.map { ($0.id, $0) }, uniquingKeysWith: { first, _ in first })
        return ids.compactMap { found[$0] }
    }
}

public extension LibraryRepository {
    /// One album or artist, for a page opened by its id.
    func musicItem(_ id: String) async throws -> LibraryEntry? {
        try await page(from: client.items(limit: 1, ids: [id])).entries.first
    }
}
