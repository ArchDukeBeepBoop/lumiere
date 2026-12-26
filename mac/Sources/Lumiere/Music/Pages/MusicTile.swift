import SwiftUI
import LumiereKit

/// What every music page needs to draw a thing and act on it.
@MainActor
struct MusicContext {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    let libraryId: String
    /// Changes when a page should ask again. See `ServerBrowserView.load`.
    var version = 0
    let app: AppModel?
    let open: (MusicPlace) -> Void
    let play: ([LibraryEntry], Int) -> Void
    let menu: (LibraryEntry) -> AnyView

    /// An album's own songs, played from the first.
    func playAlbum(_ album: LibraryEntry, shuffled: Bool = false) {
        playAll(shuffled: shuffled) { try await repository.albumTracks(album.id) }
    }

    func playAll(shuffled: Bool, _ songs: @escaping () async throws -> [LibraryEntry]) {
        Task {
            do {
                let songs = try await songs()
                guard !songs.isEmpty else { return }
                // The model's own shuffle, so turning it off restores the order.
                if let music = app?.music, music.isShuffled != shuffled { music.toggleShuffle() }
                play(songs, shuffled ? Int.random(in: songs.indices) : 0)
            } catch {
                app?.report(ConnectionState.message(for: error))
            }
        }
    }
}

/// An album, or an artist in a circle: the cover, its name and a line under
/// it. Pointing at an album offers Play without opening it.
struct MusicTile: View {
    let name: String
    var detail: String?
    let picture: ImageRequest?
    let pipeline: ImagePipeline
    var width: CGFloat = 170
    var isRound = false
    /// Its record half out of the sleeve.
    var showsRecord = false
    var onPlay: (() -> Void)?
    let onOpen: () -> Void
    @State private var isHovering = false

    var body: some View {
        VStack(alignment: isRound ? .center : .leading, spacing: Theme.Space.sm) {
            Button(action: onOpen) {
                RemoteImage(request: picture, pipeline: pipeline)
                    .frame(width: width, height: width)
                    .background(Theme.Palette.surface)
                    .clipShape(shape)
                    .overlay { shape.strokeBorder(Theme.Palette.hairline, lineWidth: 1) }
                    .contentShape(shape)
                    .background(alignment: .trailing) {
                        if showsRecord {
                            RecordDisc(picture: picture, pipeline: pipeline, size: width - Theme.Space.sm)
                                .offset(x: Theme.Art.recordPeek + (isHovering ? Theme.Art.recordNudge : 0))
                                .animation(Theme.Motion.hover, value: isHovering)
                        }
                    }
            }
            .buttonStyle(.plain)
            .labelledHelp("Open \(name)")
            .overlay(alignment: .bottomTrailing) {
                if let onPlay, isHovering {
                    Button(action: onPlay) {
                        Image(systemName: "play.fill")
                            .font(Theme.Glyph.lg())
                            .foregroundStyle(Theme.Palette.playButtonLabel)
                            .frame(width: 40, height: 40)
                            .background(Theme.Palette.playButton, in: Circle())
                    }
                    .buttonStyle(.plain)
                    .padding(Theme.Space.sm)
                    .labelledHelp("Play \(name)")
                }
            }
            VStack(alignment: isRound ? .center : .leading, spacing: 1) {
                Text(name)
                    .font(Theme.Font.cardTitleLarge)
                    .foregroundStyle(Theme.Palette.textPrimary)
                if let detail, !detail.isEmpty {
                    Text(detail)
                        .font(Theme.Font.caption)
                        .foregroundStyle(Theme.Palette.textMuted)
                }
            }
            .lineLimit(1)
            .frame(width: width, alignment: isRound ? .center : .leading)
        }
        .padding(.trailing, showsRecord ? Theme.Art.recordPeek + Theme.Art.recordNudge : 0)
        .onHover { isHovering = $0 }
    }

    private var shape: AnyInsettableShape {
        isRound ? AnyInsettableShape(Circle()) : AnyInsettableShape(RoundedRectangle(cornerRadius: Theme.Radius.card))
    }
}

/// A circle or a rounded square, as one type.
struct AnyInsettableShape: InsettableShape {
    private let make: @Sendable (CGRect, CGFloat) -> Path
    private var inset: CGFloat = 0

    init<S: InsettableShape>(_ shape: S) {
        make = { rect, inset in shape.inset(by: inset).path(in: rect) }
    }

    func path(in rect: CGRect) -> Path { make(rect, inset) }

    func inset(by amount: CGFloat) -> AnyInsettableShape {
        var copy = self
        copy.inset += amount
        return copy
    }
}

/// An album as every page draws it.
struct AlbumTile: View {
    let album: LibraryEntry
    let context: MusicContext
    var width: CGFloat = 170
    /// The year where the artist is already the page.
    var showsYear = false
    var asRecord = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        MusicTile(
            name: album.item.name,
            detail: showsYear ? album.item.productionYear.map(String.init) : album.item.albumArtist,
            picture: .poster(for: album, serverURL: context.serverURL, width: width, scale: scale),
            pipeline: context.pipeline, width: width, showsRecord: asRecord,
            onPlay: { context.playAlbum(album) },
            onOpen: { context.open(MusicPlace(id: album.id, name: album.item.name, kind: .musicAlbum)) }
        )
        .contextMenu { context.menu(album) }
    }
}

/// An artist as every page draws them.
struct ArtistTile: View {
    let artist: MusicCard
    let context: MusicContext
    var width: CGFloat = 150
    @Environment(\.displayScale) private var scale

    var body: some View {
        MusicTile(
            name: artist.name,
            picture: artist.pictureId.map {
                ImageRequest(serverURL: context.serverURL, itemId: $0, kind: .primary, tag: artist.pictureTag,
                             displayWidth: width, aspectRatio: 1, screenScale: scale)
            },
            pipeline: context.pipeline, width: width, isRound: true,
            onOpen: { context.open(MusicPlace(id: artist.id, name: artist.name, kind: .musicArtist)) }
        )
    }
}
