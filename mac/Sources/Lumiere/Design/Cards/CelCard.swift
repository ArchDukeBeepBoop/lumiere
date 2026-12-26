import SwiftUI
import LumiereKit

/// An anime film as an animation cel: the painted sheet slid aside from its own
/// pencil drawing, both on the pegs.
struct CelCard: View {
    let face: CardFace
    @State private var drawing: CGImage?

    private var height: CGFloat { Theme.Art.ticketHeight - Theme.Art.celPegs - Theme.Space.sm }
    private var width: CGFloat { height * Theme.Art.posterAspect }
    private var words: CGFloat { Theme.Space.md + width + Theme.Art.celSlide + Theme.Space.sm }

    var body: some View {
        ZStack(alignment: .topLeading) {
            pencil.offset(x: Theme.Space.md + Theme.Art.celSlide, y: Theme.Art.celPegs)
            face.poster(width: width, height: height).offset(x: Theme.Space.md, y: Theme.Art.celPegs)
            sheen
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                face.heading()
                face.caption()
                face.synopsis(lines: 6).padding(.top, Theme.Space.xs)
            }
            .cardWords(face)
            .frame(width: Theme.Art.ticketWidth - words - Theme.Space.md, height: height, alignment: .topLeading)
            .offset(x: words, y: Theme.Art.celPegs + Theme.Space.xs)
            pegs.offset(x: words, y: Theme.Space.sm)
        }
        .frame(width: Theme.Art.ticketWidth, height: Theme.Art.ticketHeight, alignment: .topLeading)
        .background { face.colour.stock }
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.badge, style: .continuous))
        .task(id: face.request) { drawing = await PencilDrawings.shared.drawing(for: face.request, face.pipeline) }
    }

    @ViewBuilder
    private var pencil: some View {
        if let drawing {
            Image(decorative: drawing, scale: 1)
                .renderingMode(.template)
                .resizable()
                .foregroundStyle(Theme.Palette.pencil)
                .frame(width: width, height: height)
                .mask {
                    LinearGradient(stops: [.init(color: .black, location: 0.8), .init(color: .clear, location: 1)],
                                   startPoint: .leading, endPoint: .trailing)
                }
                .coverHeldBack(libraryId: face.item.libraryId, isHovering: face.isHovering)
        }
    }

    /// The sheet's edge, and the light on it.
    private var sheen: some View {
        LinearGradient(stops: [.init(color: .clear, location: 0.30),
                               .init(color: Theme.Palette.onArtworkText.opacity(0.13), location: 0.36),
                               .init(color: Theme.Palette.onArtworkText.opacity(0.13), location: 0.46),
                               .init(color: .clear, location: 0.52)],
                       startPoint: .topLeading, endPoint: .bottomTrailing)
            .frame(width: width + Theme.Space.md + Theme.Space.sm, height: Theme.Art.ticketHeight)
            .overlay(alignment: .trailing) { Theme.Palette.borderStrong.frame(width: 1) }
            .allowsHitTesting(false)
    }

    private var pegs: some View {
        HStack(spacing: Theme.Space.xxxl) {
            ForEach(Array([28, 10, 28].enumerated()), id: \.offset) { _, wide in
                Capsule().fill(Theme.Palette.peg).frame(width: CGFloat(wide), height: 8)
                    .overlay { Capsule().stroke(Theme.Palette.onArtwork, lineWidth: 0.8) }
            }
        }
    }
}

/// The pencil drawings made this launch, a few megabytes at most.
///
/// Emptied on a room change with the rest. See `RoomShared`.
@MainActor
final class PencilDrawings {
    static let shared = PencilDrawings()

    private final class Held { let image: CGImage; init(_ image: CGImage) { self.image = image } }
    private let held = NSCache<NSString, Held>()

    init() { held.totalCostLimit = 6 * 1024 * 1024 }

    func clear() { held.removeAllObjects() }

    func drawing(for request: ImageRequest?, _ pipeline: ImagePipeline) async -> CGImage? {
        guard let request else { return nil }
        let key = "\(request.itemId)#\(request.tag ?? "")" as NSString
        if let known = held.object(forKey: key) { return known.image }
        guard let poster = await pipeline.image(for: request), let made = await Self.draw(poster) else { return nil }
        held.setObject(Held(made), forKey: key, cost: made.bytesPerRow * made.height)
        return made
    }

    private nonisolated static func draw(_ poster: DecodedImage) async -> CGImage? { PencilSketch.draw(poster.cgImage) }
}
