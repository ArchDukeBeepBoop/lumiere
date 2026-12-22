import SwiftUI
import LumiereKit

/// The room's Collections and Playlists shelves, as the regular Home has a
/// Collections shelf: a row of posters with See All, on the room's main view.
/// See All opens the matching tab, where every one of them is.
extension RoomHomeView {

    private static let shelfLength = 20

    @ViewBuilder
    var shelves: some View {
        if !collectionShelf.isEmpty {
            roomShelf("Collections", collectionShelf, isPlaylist: false) { filter = .collections }
        }
        if !playlistShelf.isEmpty {
            roomShelf("Playlists", playlistShelf, isPlaylist: true) { filter = .playlists }
        }
    }

    /// Newest collections first, as the regular Collections shelf; the room's
    /// playlists by name. A failed read keeps the shelf as it was.
    func loadShelves() async {
        if let fresh = try? await repository.entries(
            types: [.boxSet], sort: .dateAdded, descending: true, limit: Self.shelfLength) {
            collectionShelf = fresh
        }
        if let client = app.client, let fresh = try? await client.roomPlaylists() {
            let serverId = client.session.serverId
            playlistShelf = fresh.prefix(Self.shelfLength).map {
                LibraryEntry(item: ItemRecord(from: $0, serverId: serverId, syncedAt: Date()), userData: nil)
            }
        }
    }

    private func roomShelf(
        _ title: String, _ entries: [LibraryEntry], isPlaylist: Bool, seeAll: @escaping () -> Void
    ) -> some View {
        Shelf(title: title, action: seeAll, itemCount: entries.count, itemWidth: Theme.Art.shelfPosterWidth) {
            ForEach(entries) { entry in
                if isPlaylist {
                    NavigationLink(value: RoomPlaylistRoute(id: entry.id, name: entry.item.name)) {
                        PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                                   width: Theme.Art.shelfPosterWidth, metadata: actions(entry))
                    }
                    .buttonStyle(.plain)
                } else {
                    NavigationLink(value: DetailRoute.forEntry(entry)) {
                        PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                                   width: Theme.Art.shelfPosterWidth, metadata: actions(entry))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        // The shelf keeps its own side margin, as on the regular Home; the
        // room's page pads its content too, and the two together doubled it.
        .padding(.horizontal, -Theme.Space.shelfInset)
    }
}
