import SwiftUI
import LumiereKit

/// The cards of one home shelf, in the shape `HomeShelfShapes` gave it. Both
/// layouts draw their rows of titles through here, so a shape means the same
/// card in either.
struct ShapedShelfCards: View {
    let entries: [LibraryEntry]
    let shape: ShelfShape
    let serverURL: URL
    let pipeline: ImagePipeline
    let metadata: (LibraryEntry) -> MetadataActions?

    static func width(_ shape: ShelfShape) -> CGFloat {
        shape == .ticket ? Theme.Art.ticketWidth : Theme.Art.shelfPosterWidth
    }

    var body: some View {
        ForEach(entries) { entry in
            NavigationLink(value: DetailRoute.forEntry(entry)) {
                if shape == .ticket {
                    TicketCard(entry: entry, serverURL: serverURL, pipeline: pipeline, metadata: metadata(entry))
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
