import SwiftUI
import LumiereKit

/// The Music library's own pages, and what a song, album or artist offers for
/// listening.
extension ServerBrowserView {

    /// Listen, an album or an artist: a page that fetches for itself.
    var isMusicPage: Bool {
        guard isMusic else { return false }
        guard let last = path.last else { return scope == .listen }
        return last.kind == .musicAlbum || last.kind == .musicArtist
    }

    @ViewBuilder
    var musicPage: some View {
        if let last = path.last {
            if last.kind == .musicArtist {
                MusicArtistPage(artistId: last.id, name: last.name, context: musicContext).id(last.id)
            } else {
                MusicAlbumPage(albumId: last.id, name: last.name, context: musicContext).id(last.id)
            }
        } else {
            MusicHomePage(context: musicContext)
        }
    }

    var musicContext: MusicContext {
        MusicContext(repository: repository, pipeline: pipeline, serverURL: serverURL, libraryId: libraryId,
                     version: pageVersion, app: app, open: { open($0) },
                     play: { songs, index in onPlayAudio?(songs, index) },
                     menu: { AnyView(musicMenu(for: $0)) })
    }

    /// Steps into a page, or back to it when it is already on the way here.
    func open(_ place: MusicPlace) {
        if let index = path.firstIndex(where: { $0.id == place.id }) {
            path = Array(path.prefix(index + 1))
        } else {
            path.append((id: place.id, name: place.name, kind: place.kind))
        }
    }

    @ViewBuilder
    func listeningMenu(for entry: LibraryEntry) -> some View {
        let type = entry.item.itemType
        if type != .audio {
            Button("Play") { musicContext.playAll(shuffled: false) { try await songs(of: entry) } }
            Button("Shuffle") { musicContext.playAll(shuffled: true) { try await songs(of: entry) } }
        }
        Button("Play Next") { queue(entry) { $0.playNext($1) } }
        Button("Play Last") { queue(entry) { $0.playLast($1) } }
        Button("Start Radio") { Task { await app?.playRadio(.item(entry.id), named: entry.item.name) } }
        if type != .musicArtist { ShowInFinderCommand(app: app, items: [entry.item]) }
        if type == .audio, isMusic {
            Divider()
            if path.last?.id != entry.item.parentId, entry.item.album != nil {
                Button("Go to Album") { app?.openAlbum(of: entry) }
            }
            if let artist = entry.item.artistList.first ?? entry.item.albumArtist, path.last?.name != artist {
                Button("Go to Artist") { Task { await app?.openArtist(named: artist) } }
            }
        }
    }

    private func songs(of entry: LibraryEntry) async throws -> [LibraryEntry] {
        switch entry.item.itemType {
        case .musicArtist: return try await repository.artistTracks(entry.id)
        case .musicAlbum: return try await repository.albumTracks(entry.id)
        default: return [entry]
        }
    }

    private func queue(_ entry: LibraryEntry, _ add: @escaping (MusicPlayerModel, [LibraryEntry]) -> Void) {
        guard let app else { return }
        Task {
            do {
                add(app.music, try await songs(of: entry))
            } catch {
                app.report(ConnectionState.message(for: error))
            }
        }
    }
}
