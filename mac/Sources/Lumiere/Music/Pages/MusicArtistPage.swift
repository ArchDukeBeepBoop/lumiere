import SwiftUI
import LumiereKit

/// An artist: play them, their most played songs, their albums, and the
/// albums they only appear on.
struct MusicArtistPage: View {
    let artistId: String
    let name: String
    let context: MusicContext
    @State private var songs: [LibraryEntry] = []
    @State private var albums: [LibraryEntry]?
    @State private var photoTag: String?
    @State private var failure: String?
    @Environment(\.displayScale) private var scale

    private let portrait: CGFloat = 200

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.xxl) {
                header
                if let failure {
                    Text(failure).font(Theme.Font.body).foregroundStyle(Theme.Palette.danger)
                }
                if !songs.isEmpty {
                    section("Top Songs") {
                        MusicTrackList(songs: songs, context: context, isRanked: true, hidesArtist: name, showsCover: true)
                    }
                }
                wall("Albums", own)
                wall("Appears On", guest)
            }
            .padding(.horizontal, Theme.Space.shelfInset)
            .padding(.vertical, Theme.Space.xl)
        }
        .keepsPlace()
        .task(id: "\(artistId)#\(context.version)") { await load() }
    }

    private var own: [LibraryEntry] { (albums ?? []).filter { $0.item.isAlbum(by: name) } }
    private var guest: [LibraryEntry] { (albums ?? []).filter { !$0.item.isAlbum(by: name) } }

    private var header: some View {
        HStack(spacing: Theme.Space.xl) {
            RemoteImage(request: picture, pipeline: context.pipeline)
                .frame(width: portrait, height: portrait)
                .background(Theme.Palette.surface)
                .clipShape(Circle())
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                Text(name).font(Theme.Font.hero).foregroundStyle(Theme.Palette.textPrimary).lineLimit(2)
                if let albums {
                    Text("\(albums.count) album\(albums.count == 1 ? "" : "s")")
                        .font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textMuted)
                }
                MusicPlayButtons(
                    onPlay: { context.playAll(shuffled: false) { try await context.repository.artistTracks(artistId) } },
                    onShuffle: { context.playAll(shuffled: true) { try await context.repository.artistTracks(artistId) } },
                    onRadio: { Task { await context.app?.playRadio(.item(artistId), named: name) } }
                )
                .padding(.top, Theme.Space.sm)
            }
            Spacer(minLength: 0)
        }
    }

    /// Their photo, or their newest album's cover where the server has none.
    private var picture: ImageRequest? {
        if let photoTag {
            return ImageRequest(serverURL: context.serverURL, itemId: artistId, kind: .primary, tag: photoTag,
                                displayWidth: portrait, aspectRatio: 1, screenScale: scale)
        }
        let cover = own.first { $0.item.primaryTag != nil } ?? guest.first { $0.item.primaryTag != nil }
        return cover.flatMap { .poster(for: $0, serverURL: context.serverURL, width: portrait, scale: scale) }
    }

    private func section(_ title: String, @ViewBuilder _ content: () -> some View) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            Text(title).font(Theme.Font.shelfTitle).foregroundStyle(Theme.Palette.textPrimary)
            content()
        }
    }

    @ViewBuilder
    private func wall(_ title: String, _ albums: [LibraryEntry]) -> some View {
        if !albums.isEmpty {
            section(title) {
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 170), spacing: Theme.Space.tileGap, alignment: .topLeading)],
                          alignment: .leading, spacing: Theme.Space.xl) {
                    ForEach(albums) { AlbumTile(album: $0, context: context, showsYear: title == "Albums") }
                }
            }
        }
    }

    private func load() async {
        failure = nil
        do {
            async let top = context.repository.artistTopSongs(artistId)
            async let made = context.repository.artistAlbums(artistId)
            async let artist = context.repository.musicItem(artistId)
            (songs, albums) = try await (top, made)
            photoTag = try await artist?.item.primaryTag
        } catch {
            if albums == nil { failure = ConnectionState.message(for: error) }
        }
    }
}
