import SwiftUI
import LumiereKit

/// A Top 10 row: each cover beside its number, or plain covers with that off
/// in Settings › Home.
struct MusicTopTen<Item: Identifiable, Tile: View>: View {
    let title: String
    let subtitle: String
    let items: [Item]
    let width: CGFloat
    @ViewBuilder let tile: (Item) -> Tile
    @AppStorage(Preference.ranksTopTen.name) private var ranked = Preference.ranksTopTen.defaultValue

    var body: some View {
        if !items.isEmpty {
            Shelf(title: title, subtitle: subtitle, itemCount: items.count,
                  itemWidth: ranked ? RankedCard<EmptyView>.width(card: width) : width) {
                ForEach(Array(items.enumerated()), id: \.element.id) { index, item in
                    if ranked {
                        RankedCard(rank: index + 1) { tile(item) }
                    } else {
                        tile(item)
                    }
                }
            }
        }
    }
}

/// The Top 10 over the Albums tab. A failed read keeps what is shown.
struct TopAlbumsRow: View {
    let context: MusicContext
    @State private var albums: [LibraryEntry] = []

    var body: some View {
        MusicTopTen(title: "Top 10 Albums", subtitle: "By plays, then favourites, then how much of each you have",
                    items: albums, width: 170) { AlbumTile(album: $0, context: context) }
            .task(id: context.libraryId) {
                do {
                    albums = try await context.repository.musicShelf(.topAlbums, libraryId: context.libraryId, limit: 10)
                } catch {
                    Diagnostics.log("[music] top albums: \(error)")
                }
            }
    }
}

/// The Top 10 over the Artists tab.
struct TopArtistsRow: View {
    let context: MusicContext
    @State private var artists: [MusicCard] = []

    var body: some View {
        MusicTopTen(title: "Top 10 Artists", subtitle: "By plays, then how much of each you have",
                    items: artists, width: 150) { ArtistTile(artist: $0, context: context) }
            .task(id: context.libraryId) {
                do {
                    artists = try await context.repository.topArtists(libraryId: context.libraryId)
                } catch {
                    Diagnostics.log("[music] top artists: \(error)")
                }
            }
    }
}
