import SwiftUI
import LumiereKit

/// A library on the home screen: a fanned stack of three of its posters, with
/// its name and count beside them.
///
/// It was a portrait card with one poster — the library's best-rated title —
/// and a name over the bottom of it, which made it look exactly like a film or a
/// show sitting in a row of them (the Director, 2026-12-06). A wide card with a
/// pile of cases says "a place with many things in it" at a glance, and still
/// shows what kind of things. Three small posters cost less than the one large
/// one did, and none carries a shadow: eleven cards of three would each need an
/// offscreen buffer for it. See `Theme.Art.libraryStackWidth`.
struct LibraryCard: View {
    let item: LibraryCardItem
    let serverURL: URL
    let pipeline: ImagePipeline
    @State private var isHovering = false
    @Environment(\.displayScale) private var scale

    private var width: CGFloat { Theme.Art.libraryStackWidth }
    private var height: CGFloat { Theme.Art.libraryStackHeight }
    private var posterWidth: CGFloat { Theme.Art.libraryStackPosterWidth }
    private var posterHeight: CGFloat { posterWidth / Theme.Art.posterAspect }

    /// Up to three titles that actually have a poster, best-rated first.
    /// Walked rather than taking the first three: a title not yet scraped has
    /// none, and a gap in the pile reads as a fault.
    private var requests: [ImageRequest] {
        var found: [ImageRequest] = []
        for entry in item.artwork where found.count < 3 {
            if let request = ImageRequest.poster(for: entry, serverURL: serverURL, width: posterWidth, scale: scale) {
                found.append(request)
            }
        }
        return found
    }

    var body: some View {
        HStack(spacing: Theme.Space.lg) {
            stack
                .frame(width: posterWidth + (Theme.Art.libraryStackSpread + Theme.Art.libraryStackOverhang) * 2,
                       height: height)
            label
            Spacer(minLength: 0)
        }
        .padding(.horizontal, Theme.Space.md)
        .frame(width: width, height: height)
        .background(
            LinearGradient(colors: [Theme.Palette.surfaceRaised, Theme.Palette.surface],
                           startPoint: .topLeading, endPoint: .bottomTrailing)
        )
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.posterLarge, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: Theme.Radius.posterLarge, style: .continuous)
                .strokeBorder(Theme.Palette.hairline, lineWidth: 1)
        }
        // The same lift every other card takes, at the same numbers, with the
        // shadow radius at zero when idle.
        .shadow(
            color: isHovering ? Theme.Palette.cardShadow : .clear,
            radius: isHovering ? Theme.Elevation.hoverShadow : 0,
            y: isHovering ? Theme.Elevation.hoverShadowY : 0
        )
        .scaleEffect(isHovering ? Theme.Elevation.hoverScale : 1)
        .animation(Theme.Motion.hover, value: isHovering)
        .contentShape(Rectangle())
        .onHover { isHovering = $0 }
        .labelledHelp("Open \(item.name)")
        // One thing to a screen reader: the pile is decoration, the name the control.
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(item.name)
        .accessibilityValue(item.subtitle)
    }

    /// Back to front: leaning left, leaning right, then upright on top. The pile
    /// opens a little on hover, the way a hand fans cases.
    @ViewBuilder
    private var stack: some View {
        let shown = requests
        if shown.isEmpty {
            Image(systemName: LibraryGlyph.name(for: item.library.collectionType))
                .font(.system(size: posterWidth * 0.7, weight: .regular))
                .foregroundStyle(Theme.Palette.textMuted)
        } else {
            let fan = isHovering ? 1.25 : 1.0
            ZStack {
                ForEach(Array(shown.enumerated().reversed()), id: \.offset) { index, request in
                    let lean: Double = index == 0 ? 0 : (index == 1 ? Theme.Art.libraryStackTilt : -Theme.Art.libraryStackTilt)
                    let shift: CGFloat = index == 0 ? 0 : (index == 1 ? Theme.Art.libraryStackSpread : -Theme.Art.libraryStackSpread)
                    RemoteImage(request: request, pipeline: pipeline)
                        .frame(width: posterWidth, height: posterHeight)
                        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.poster, style: .continuous))
                        .overlay {
                            RoundedRectangle(cornerRadius: Theme.Radius.poster, style: .continuous)
                                .strokeBorder(Theme.Palette.hairline, lineWidth: 1)
                        }
                        .rotationEffect(.degrees(lean * fan), anchor: .bottom)
                        .offset(x: shift * fan)
                }
            }
        }
    }

    private var label: some View {
        VStack(alignment: .leading, spacing: Theme.Space.xxs) {
            Image(systemName: LibraryGlyph.name(for: item.library.collectionType))
                .font(Theme.Font.caption)
                .foregroundStyle(Theme.Palette.textMuted)
            Text(item.name)
                .font(Theme.Font.libraryTitle)
                .foregroundStyle(Theme.Palette.textPrimary)
                .lineLimit(2)
                .minimumScaleFactor(0.75)
                .multilineTextAlignment(.leading)
            Text(item.subtitle)
                .font(Theme.Font.caption)
                .foregroundStyle(Theme.Palette.textMuted)
                .lineLimit(1)
        }
    }
}
