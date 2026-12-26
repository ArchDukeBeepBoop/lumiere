import SwiftUI
import LumiereKit

/// An anime series as a manga volume with its jacket open: the spine, the cover
/// in its paper band, and the inside flap.
struct VolumeCard: View {
    let face: CardFace

    var body: some View {
        HStack(spacing: 0) {
            spine
            face.poster(showsProgress: false)
                .overlay(alignment: .leading) { crease(.leading, width: 9) }
                .overlay(alignment: .bottom) { band }
            flap
        }
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.badge, style: .continuous))
    }

    private var seasons: Int { max(1, face.counts?.seasons ?? face.item.childCount ?? 1) }

    private var spine: some View {
        VStack(spacing: Theme.Space.xs) {
            Text("\(seasons)").font(Theme.Font.cardFigure).padding(.top, Theme.Space.sm)
            Rectangle().fill(Theme.Palette.onArtworkTextMuted).frame(width: 18, height: 1)
            Group {
                if let characters = SpineTitle.characters(face.item.originalTitle) {
                    VStack(spacing: 0) {
                        ForEach(Array(characters.enumerated()), id: \.offset) { Text($1).fixedSize() }
                    }
                    .font(Theme.Font.cardSpineJapanese)
                } else {
                    SidewaysTitle(text: face.title, length: Theme.Art.ticketHeight - 56)
                }
            }
            .frame(maxHeight: .infinity)
            .cardWords(face)
        }
        .padding(.bottom, Theme.Space.xs)
        .foregroundStyle(Theme.Palette.onArtworkText)
        .frame(width: Theme.Art.volumeSpine, height: Theme.Art.ticketHeight)
        .background { Rounded(colour: face.colour.shade(Theme.Art.spineShade)) }
    }

    private var band: some View {
        HStack {
            if let episodes = face.counts?.episodes { Text("\(episodes) episode\(episodes == 1 ? "" : "s")") }
            Spacer(minLength: Theme.Space.xs)
            if let rating = face.rating { Text(rating) }
        }
        .font(Theme.Font.cardBand)
        .foregroundStyle(Theme.Palette.onLabel)
        .padding(.horizontal, Theme.Space.sm)
        .frame(width: Theme.Art.cardPosterWidth, height: Theme.Art.volumeBand)
        .background(Theme.Palette.label)
        .overlay(alignment: .top) { face.colour.shade(Theme.Art.stripeShade).frame(height: 3) }
    }

    private var flap: some View {
        VStack(alignment: .leading, spacing: Theme.Space.xs) {
            face.heading()
            Text(face.facts ?? "").font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.textSecondary).lineLimit(1)
            face.synopsis(lines: 6).padding(.top, Theme.Space.xs)
            Spacer(minLength: 0)
        }
        .padding(Theme.Space.lg)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        .cardWords(face)
        .background { face.colour.stock }
        .overlay(alignment: .leading) { crease(.leading, width: 12) }
    }

    /// The shade where the paper folds.
    private func crease(_ edge: UnitPoint, width: CGFloat) -> some View {
        LinearGradient(colors: [Theme.Palette.onArtwork.opacity(0.4), .clear], startPoint: edge, endPoint: .trailing).frame(width: width)
    }
}

/// A title lying down a spine.
struct SidewaysTitle: View {
    let text: String
    let length: CGFloat

    var body: some View {
        Text(text)
            .font(Theme.Font.cardSpine)
            .lineLimit(1)
            .frame(width: length, alignment: .leading)
            .rotationEffect(.degrees(90))
            .frame(width: Theme.Art.boxSpine, height: length)
    }
}

/// A spine's curve: darker at both edges.
struct Rounded: View {
    let colour: Color

    var body: some View {
        colour.overlay {
            LinearGradient(colors: [Theme.Palette.onArtwork.opacity(0.5), .clear, Theme.Palette.onArtwork.opacity(0.6)],
                           startPoint: .leading, endPoint: .trailing)
        }
    }
}
