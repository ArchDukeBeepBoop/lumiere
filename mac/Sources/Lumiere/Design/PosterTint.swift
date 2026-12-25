import SwiftUI
import LumiereKit

/// The colour a poster lends to the card around it: a ticket's stock, or the
/// ground behind a poster standing in for a still. Read from the poster already
/// decoded for the card, so it costs no second download.
struct PosterTint: ViewModifier {
    let request: ImageRequest?
    let pipeline: ImagePipeline
    @State private var tint: Color?

    func body(content: Content) -> some View {
        content
            .background {
                ZStack {
                    Theme.Palette.surface
                    tint?.opacity(Theme.Art.ticketTint)
                }
            }
            .task(id: request) {
                tint = nil
                guard let request, let image = await pipeline.image(for: request) else { return }
                tint = await Self.colour(of: image).map { Color(nsColor: NSColor(hex: $0)) }
            }
    }

    /// Nil for a near-grey poster, which leaves the plain surface.
    private nonisolated static func colour(of image: DecodedImage) async -> UInt32? {
        ArtworkAccent.colour(from: image.cgImage)
    }
}

/// A whole poster centred on its own colour, for a landscape card whose title
/// has no landscape picture. 267 titles here have only a poster (2026-12-24),
/// and stretching one to 16:9 is blurry.
struct PosterPlate: View {
    let request: ImageRequest
    let pipeline: ImagePipeline
    let height: CGFloat

    var body: some View {
        RemoteImage(request: request, pipeline: pipeline)
            .frame(width: posterHeight * Theme.Art.posterAspect, height: posterHeight)
            .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.poster, style: .continuous))
            .frame(maxWidth: .infinity, maxHeight: .infinity)
            .modifier(PosterTint(request: request, pipeline: pipeline))
    }

    private var posterHeight: CGFloat { height - Theme.Space.lg * 2 }
}
