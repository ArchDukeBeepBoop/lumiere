import SwiftUI
import LumiereKit

/// The top of Favourites: what to pick up, what is still waiting, in an order
/// that changes daily, and the starred episodes as stills.
struct FavouritesShelvesView: View {
    let shelves: FavouriteShelves
    let serverURL: URL
    let pipeline: ImagePipeline
    let app: AppModel?
    let actions: (LibraryEntry) -> MetadataActions?

    var body: some View {
        if !shelves.keepGoing.isEmpty {
            wide("Keep Going", note: "Starred, and partway through", shelves.keepGoing)
        }
        if !shelves.waiting.isEmpty {
            Shelf(title: "Waiting for You", note: "Starred, not started",
                  itemCount: shelves.waiting.count, itemWidth: Theme.Art.shelfPosterWidth) {
                ForEach(shelves.waiting) { entry in
                    NavigationLink(value: DetailRoute.forEntry(entry)) {
                        PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                                   width: Theme.Art.shelfPosterWidth, metadata: actions(entry))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
        if !shelves.moments.isEmpty {
            wide("Starred Episodes", note: nil, shelves.moments)
        }
    }

    private func wide(_ title: String, note: String?, _ entries: [LibraryEntry]) -> some View {
        Shelf(title: title, note: note, itemCount: entries.count, itemWidth: Theme.Art.continueCardWidth) {
            ForEach(entries) { entry in
                NavigationLink(value: DetailRoute.forEntry(entry)) {
                    WideCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                             width: Theme.Art.continueCardWidth, preferSeriesThumb: entry.item.type != "Episode",
                             metadata: actions(entry),
                             // A show is not one thing to play; its page is where to start.
                             onPlay: entry.item.itemType == .series ? nil : { app?.nowPlayingItemId = entry.item.id })
                }
                .buttonStyle(.plain)
            }
        }
    }
}
