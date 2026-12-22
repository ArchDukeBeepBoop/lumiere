import SwiftUI
import LumiereKit

/// The cards of one home shelf, in the shape `HomeShelfShapes` gave it. Both
/// layouts draw their discovery rows through here, so a shape means the same
/// card in either.
struct ShapedShelfCards: View {
    let entries: [LibraryEntry]
    let shape: ShelfShape
    let serverURL: URL
    let pipeline: ImagePipeline
    let metadata: (LibraryEntry) -> MetadataActions?
    let onPlay: (String) -> Void

    static func width(_ shape: ShelfShape) -> CGFloat {
        shape == .wide ? Theme.Art.continueCardWidth : Theme.Art.shelfPosterWidth
    }

    var body: some View {
        ForEach(entries) { entry in
            NavigationLink(value: DetailRoute.forEntry(entry)) {
                if shape == .wide {
                    WideCard(
                        entry: entry, serverURL: serverURL, pipeline: pipeline,
                        width: Theme.Art.continueCardWidth,
                        metadata: metadata(entry),
                        // A show is not one thing to play; its page is where to start.
                        onPlay: entry.item.itemType == .series ? nil : { onPlay(entry.item.id) }
                    )
                } else {
                    PosterCard(
                        entry: entry, serverURL: serverURL, pipeline: pipeline,
                        width: Theme.Art.shelfPosterWidth,
                        metadata: metadata(entry)
                    )
                }
            }
            .buttonStyle(.plain)
        }
    }
}

extension HomeModel {
    /// See `HomeShelfShapes`; a Latest row's turn is its place among the Latest rows.
    func shelfShape(for section: HomeSection, varied: Bool) -> ShelfShape {
        var position = 0
        if case .latest(let id) = section {
            position = libraryShelves.firstIndex { $0.library.id == id } ?? 0
        }
        return HomeShelfShapes.shape(for: section, latestPosition: position, varied: varied)
    }
}
