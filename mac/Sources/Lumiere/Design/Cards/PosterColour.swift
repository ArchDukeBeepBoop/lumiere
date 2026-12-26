import SwiftUI
import LumiereKit

/// The colour of a poster, read from the picture already decoded for the card.
struct PosterColour: Equatable {
    /// Nil for a near-grey poster, or one not read yet.
    var hex: UInt32?

    /// The same hue at a chosen brightness, for a spine or a stripe.
    func shade(_ brightness: Double) -> Color {
        guard let hex, let colour = NSColor(hex: hex).usingColorSpace(.deviceRGB) else {
            return Theme.Palette.tapeShell
        }
        return Color(nsColor: NSColor(hue: colour.hueComponent, saturation: colour.saturationComponent * 0.85,
                                      brightness: brightness, alpha: 1))
    }

    /// The plain surface with a little of it in, as a ticket's stock is.
    var stock: some View {
        ZStack {
            Theme.Palette.surface
            hex.map { Color(nsColor: NSColor(hex: $0)).opacity(Theme.Art.ticketTint) }
        }
    }

    static func read(_ request: ImageRequest?, _ pipeline: ImagePipeline) async -> PosterColour {
        guard let request, let image = await pipeline.image(for: request) else { return PosterColour() }
        return PosterColour(hex: await colour(of: image))
    }

    private nonisolated static func colour(of image: DecodedImage) async -> UInt32? {
        ArtworkAccent.colour(from: image.cgImage)
    }
}
