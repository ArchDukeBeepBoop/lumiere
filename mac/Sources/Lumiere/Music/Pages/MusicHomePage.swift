import SwiftUI
import LumiereKit

/// Listen, the Music library's front page: stations from your own songs, what
/// you've been playing, the Top 10s, what is new and what you've not heard.
struct MusicHomePage: View {
    let context: MusicContext
    @State private var shelves: [MusicShelfKind: [LibraryEntry]] = [:]
    @State private var artists: [MusicCard] = []
    @State private var failure: String?
    @State private var isLoading = true
    @AppStorage(Preference.homeVariedShelves.name) private var varied = Preference.homeVariedShelves.defaultValue

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.shelfGap) {
                if let failure, shelves.isEmpty {
                    Text(failure).font(Theme.Font.body).foregroundStyle(Theme.Palette.danger)
                        .padding(.horizontal, Theme.Space.shelfInset)
                }
                MusicStations(context: context)
                albums(.played, "Recently Played")
                topSongs
                MusicTopTen(title: "Top 10 Albums", subtitle: "By plays, then favourites, then how much of each you have",
                            items: shelves[.topAlbums] ?? [], width: 170) { AlbumTile(album: $0, context: context) }
                MusicTopTen(title: "Top 10 Artists", subtitle: "By plays, then how much of each you have",
                            items: artists, width: 150) { ArtistTile(artist: $0, context: context) }
                albums(.added, "Recently Added")
                albums(.rediscover, "Not Played Yet", subtitle: "A different handful every day")
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .keepsPlace("music:home")
        .overlay { if isLoading, shelves.isEmpty { ProgressView() } }
        .task(id: "\(context.libraryId)#\(context.version)") { await load() }
        // A song counted while the page is open belongs on it.
        .onChange(of: context.app?.music.current?.id) { Task { await load() } }
    }

    @ViewBuilder
    private func albums(_ kind: MusicShelfKind, _ title: String, subtitle: String? = nil) -> some View {
        if let albums = shelves[kind], !albums.isEmpty {
            Shelf(title: title, subtitle: subtitle, itemCount: albums.count,
                  itemWidth: varied ? 170 + Theme.Art.recordPeek + Theme.Art.recordNudge : 170) {
                ForEach(albums) { AlbumTile(album: $0, context: context, asRecord: varied) }
            }
        }
    }

    @ViewBuilder
    private var topSongs: some View {
        if let songs = shelves[.topSongs], !songs.isEmpty {
            VStack(alignment: .leading, spacing: Theme.Space.md) {
                Text("Top 10 Songs").font(Theme.Font.shelfTitle).foregroundStyle(Theme.Palette.textPrimary)
                MusicTrackList(songs: songs, context: context, isRanked: true, showsCover: true)
                    .frame(maxWidth: 820)
            }
            .padding(.horizontal, Theme.Space.shelfInset)
        }
    }

    /// Asked for side by side. A row that fails keeps what it showed.
    private func load() async {
        let repository = context.repository, library = context.libraryId
        await withTaskGroup(of: (MusicShelfKind, Result<[LibraryEntry], Error>).self) { group in
            for kind in MusicShelfKind.allCases {
                group.addTask {
                    let limit = kind == .topAlbums || kind == .topSongs ? 10 : 20
                    do {
                        return (kind, .success(try await repository.musicShelf(kind, libraryId: library, limit: limit)))
                    } catch {
                        return (kind, .failure(error))
                    }
                }
            }
            for await (kind, answer) in group {
                switch answer {
                case .success(let entries): shelves[kind] = entries; failure = nil
                case .failure(let error):
                    if !Task.isCancelled { failure = ConnectionState.message(for: error) }
                }
            }
        }
        if let top = try? await repository.topArtists(libraryId: library) { artists = top }
        isLoading = false
    }
}

/// Radio from your own library: press one and it plays.
struct MusicStations: View {
    let context: MusicContext

    private struct Station: Identifiable {
        let name: String
        let line: String
        let icon: String
        let kind: MusicStation
        var id: String { name }
    }

    private let stations = [
        Station(name: "Your Mix", line: "Like what you play", icon: "person.wave.2", kind: .you),
        Station(name: "Not Played Yet", line: "Songs you own and haven't heard here", icon: "circle.dashed", kind: .unplayed),
        Station(name: "Everything", line: "Your whole library", icon: "shuffle", kind: .library),
    ] + [2020, 2010, 2000, 1990, 1980, 1970].map {
        Station(name: "\($0)s", line: "Songs from the decade", icon: "calendar", kind: .decade($0))
    }

    var body: some View {
        Shelf(title: "Stations", subtitle: "Endless music from your own library", itemCount: stations.count, itemWidth: 210) {
            ForEach(stations) { station in
                Button { Task { await context.app?.playRadio(station.kind, named: station.name) } } label: {
                    HStack(spacing: Theme.Space.md) {
                        Image(systemName: station.icon)
                            .font(Theme.Glyph.lg())
                            .foregroundStyle(Theme.Palette.accent)
                            .frame(width: 28)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(station.name).font(Theme.Font.cardTitleLarge).foregroundStyle(Theme.Palette.textPrimary)
                            Text(station.line).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                                .lineLimit(2).multilineTextAlignment(.leading)
                        }
                        Spacer(minLength: 0)
                    }
                    .padding(Theme.Space.md)
                    .frame(width: 210, height: 72)
                    .background(Theme.Palette.surface, in: RoundedRectangle(cornerRadius: Theme.Radius.card))
                    .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .labelledHelp("Play \(station.name)")
            }
        }
    }
}
