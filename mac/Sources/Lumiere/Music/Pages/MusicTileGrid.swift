import SwiftUI
import LumiereKit

/// Albums or artists as a wall of covers filling the width, under a Top 10.
struct MusicTileGrid<Header: View>: View {
    let entries: [LibraryEntry]
    let context: MusicContext
    let onReachedEnd: (LibraryEntry) async -> Void
    @ViewBuilder let header: Header
    @Environment(\.displayScale) private var scale

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.xl) {
                header
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 170), spacing: Theme.Space.tileGap, alignment: .top)],
                          alignment: .leading, spacing: Theme.Space.xl) {
                    ForEach(entries) { entry in
                        tile(entry).task { await onReachedEnd(entry) }
                    }
                }
                .padding(.horizontal, Theme.Space.shelfInset)
            }
            .padding(.vertical, Theme.Space.xl)
        }
    }

    @ViewBuilder
    private func tile(_ entry: LibraryEntry) -> some View {
        if entry.item.itemType == .musicArtist {
            ArtistTile(artist: MusicCard(entry.item), context: context, width: 170)
                .contextMenu { context.menu(entry) }
        } else {
            AlbumTile(album: entry, context: context)
        }
    }
}
