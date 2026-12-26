import SwiftUI
import LumiereKit

/// A record, its label coloured by the album's cover.
struct RecordDisc: View {
    let picture: ImageRequest?
    let pipeline: ImagePipeline
    let size: CGFloat
    @State private var colour = PosterColour()

    var body: some View {
        ZStack {
            Circle().fill(Theme.Palette.vinyl)
            ForEach([0.92, 0.80, 0.68, 0.56, 0.46], id: \.self) { ring in
                Circle().stroke(Theme.Palette.onArtworkText.opacity(0.08), lineWidth: 1)
                    .frame(width: size * ring, height: size * ring)
            }
            Circle().fill(colour.shade(Theme.Art.stripeShade)).frame(width: size * 0.36, height: size * 0.36)
            Circle().fill(Theme.Palette.vinyl).frame(width: 5, height: 5)
        }
        .frame(width: size, height: size)
        .task(id: picture) { colour = await PosterColour.read(picture, pipeline) }
        .accessibilityHidden(true)
    }
}
