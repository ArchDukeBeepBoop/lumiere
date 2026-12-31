import SwiftUI
import LumiereKit

/// An album: its cover, what it is, its songs by disc, and what else its
/// artist made.
struct MusicAlbumPage: View {
    let albumId: String
    let name: String
    let context: MusicContext
    @State private var album: LibraryEntry?
    @State private var songs: [LibraryEntry]?
    @State private var others: [LibraryEntry] = []
    @State private var failure: String?
    @Environment(\.displayScale) private var scale

    private let cover: CGFloat = 240

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.xxl) {
                header.padding(.horizontal, Theme.Space.shelfInset)
                if let songs, !songs.isEmpty {
                    ForEach(discs(songs), id: \.number) { disc in
                        VStack(alignment: .leading, spacing: Theme.Space.sm) {
                            if let number = disc.number {
                                Text("Disc \(number)").font(Theme.Font.sectionHeader)
                                    .foregroundStyle(Theme.Palette.textSecondary)
                            }
                            MusicTrackList(songs: disc.songs, context: playingWhole(songs, disc.songs),
                                           hidesArtist: album?.item.albumArtist)
                        }
                    }
                    .padding(.horizontal, Theme.Space.shelfInset)
                } else if let failure {
                    Text(failure).font(Theme.Font.body).foregroundStyle(Theme.Palette.danger)
                        .padding(.horizontal, Theme.Space.shelfInset)
                } else if songs != nil {
                    Text("No songs here.").font(Theme.Font.body).foregroundStyle(Theme.Palette.textMuted)
                        .padding(.horizontal, Theme.Space.shelfInset)
                }
                if !others.isEmpty, let artist = album?.item.albumArtist {
                    Shelf(title: "More by \(artist)", itemCount: others.count, itemWidth: 170) {
                        ForEach(others) { AlbumTile(album: $0, context: context, showsYear: true) }
                    }
                }
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .keepsPlace()
        .task(id: "\(albumId)#\(context.version)") { await load() }
    }

    private var header: some View {
        HStack(alignment: .bottom, spacing: Theme.Space.xl) {
            RemoteImage(request: album.flatMap {
                .poster(for: $0, serverURL: context.serverURL, width: cover, scale: scale)
            }, pipeline: context.pipeline)
                .frame(width: cover, height: cover)
                .background(Theme.Palette.surface)
                .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.card))
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                Text(album?.item.name ?? name)
                    .font(Theme.Font.hero)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .lineLimit(3)
                if let artist = album?.item.albumArtist {
                    Button(artist) { Task { await context.app?.openArtist(named: artist) } }
                        .buttonStyle(.plain)
                        .font(Theme.Font.shelfHeader)
                        .foregroundStyle(Theme.Palette.accent)
                }
                Text(facts).font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textMuted)
                MusicPlayButtons(
                    onPlay: { context.playAll(shuffled: false) { songs ?? [] } },
                    onShuffle: { context.playAll(shuffled: true) { songs ?? [] } },
                    onRadio: { Task { await context.app?.playRadio(.item(albumId), named: album?.item.name ?? name) } }
                )
                .disabled(songs?.isEmpty != false)
                .padding(.top, Theme.Space.sm)
            }
            Spacer(minLength: 0)
        }
        .contextMenu { if let album { context.menu(album) } }
    }

    /// "2003 · 12 songs · 48 min · Lossless"
    private var facts: String {
        let songs = songs ?? []
        let minutes = Int(songs.compactMap(\.item.runtimeSeconds).reduce(0, +) / 60)
        var parts: [String] = []
        if let year = album?.item.productionYear { parts.append(String(year)) }
        if !songs.isEmpty {
            parts.append("\(songs.count) song\(songs.count == 1 ? "" : "s")")
            parts.append(minutes >= 60 ? "\(minutes / 60) hr \(minutes % 60) min" : "\(max(1, minutes)) min")
            if songs.allSatisfy({ $0.item.path?.lowercased().hasSuffix(".flac") == true }) { parts.append("Lossless") }
        }
        return parts.joined(separator: " · ")
    }

    /// Discs named only where there is more than one.
    private func discs(_ songs: [LibraryEntry]) -> [(number: Int?, songs: [LibraryEntry])] {
        let groups = Dictionary(grouping: songs) { $0.item.parentIndexNumber ?? 1 }
        guard groups.count > 1 else { return [(nil, songs)] }
        return groups.keys.sorted().map { ($0, groups[$0] ?? []) }
    }

    /// Clicking a song on disc one goes on into disc two.
    private func playingWhole(_ all: [LibraryEntry], _ disc: [LibraryEntry]) -> MusicContext {
        MusicContext(repository: context.repository, pipeline: context.pipeline, serverURL: context.serverURL,
                     libraryId: context.libraryId, version: context.version, app: context.app, open: context.open,
                     play: { _, index in
                         context.play(all, all.firstIndex { $0.id == disc[index].id } ?? 0)
                     }, menu: context.menu)
    }

    private func load() async {
        failure = nil
        do {
            async let item = context.repository.musicItem(albumId)
            async let tracks = context.repository.albumTracks(albumId)
            (album, songs) = try await (item, tracks)
        } catch {
            if songs == nil { failure = ConnectionState.message(for: error) }
            return
        }
        guard let artist = album?.item.albumArtist,
              let card = try? await context.repository.musicArtist(named: artist, libraryId: context.libraryId),
              let albums = try? await context.repository.artistAlbums(card.id) else { return }
        others = albums.filter { $0.id != albumId && $0.item.isAlbum(by: artist) }
    }
}
