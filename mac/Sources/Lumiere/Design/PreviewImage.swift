import SwiftUI
import LumiereKit

/// A picture that is not on the server yet: a provider's poster offered in
/// Identify or the artwork picker. It has no item id to cache under, so it
/// stays out of `ImagePipeline`, but it is decoded at the size it is drawn. A
/// provider's original can be 2000 × 3000.
struct PreviewImage: View {
    let url: URL?
    let width: CGFloat
    let height: CGFloat
    var contentMode: ContentMode = .fill

    @Environment(\.displayScale) private var scale
    @State private var image: CGImage?

    var body: some View {
        ZStack {
            Rectangle().fill(Theme.Palette.surface)
            if let image {
                Image(image, scale: scale, label: Text(""))
                    .resizable()
                    .aspectRatio(contentMode: contentMode)
            }
        }
        .frame(width: width, height: height)
        .clipped()
        .onDisappear { image = nil }
        .task(id: url) {
            image = nil
            guard let url else { return }
            image = await Self.load(url, maxPixelSize: Int(max(width, height) * scale))
        }
    }

    private nonisolated static func load(_ url: URL, maxPixelSize: Int) async -> CGImage? {
        guard let (data, _) = try? await QuietSession.shared.data(from: url) else { return nil }
        return Downsample.decode(data: data, maxPixelSize: maxPixelSize)
    }
}
