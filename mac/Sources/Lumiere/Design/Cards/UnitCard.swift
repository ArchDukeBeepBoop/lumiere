import SwiftUI
import LumiereKit

/// A title as a wargame's unit card: its name on a bar, then its characteristics.
struct UnitCard: View {
    let face: CardFace

    var body: some View {
        HStack(spacing: 0) {
            face.poster()
            VStack(alignment: .leading, spacing: Theme.Space.sm) {
                Text(face.title.uppercased())
                    .font(Theme.Font.ticketTitle)
                    .foregroundStyle(Theme.Palette.onArtworkText)
                    .lineLimit(1)
                    .minimumScaleFactor(0.6)
                    .padding(.horizontal, Theme.Space.md)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .frame(height: 40)
                    .background(face.colour.shade(Theme.Art.barShade))
                    .overlay(alignment: .bottom) { Theme.Palette.brass.frame(height: 1.5) }
                HStack(spacing: Theme.Space.sm) {
                    ForEach(stats, id: \.name) { Stat(name: $0.name, value: $0.value) }
                }
                .padding(.horizontal, Theme.Space.md)
                face.synopsis(lines: 5).padding(.horizontal, Theme.Space.md)
                Spacer(minLength: 0)
            }
            .cardWords(face)
        }
        .background { face.colour.stock }
        .clipShape(Chamfer())
        .overlay { Chamfer().stroke(Theme.Palette.brass, lineWidth: 1.5) }
    }

    private var stats: [(name: String, value: String)] {
        let rating = Rating.text(face.item.communityRating).map { $0 + "+" } ?? "–"
        if let counts = face.counts {
            return [("SEASONS", "\(counts.seasons)"), ("EPISODES", "\(counts.episodes)"),
                    ("RATING", rating), ("LEFT", "\(counts.left)")]
        }
        let minutes = face.item.runtimeSeconds.map { "\(Int($0 / 60))" } ?? "–"
        return [("YEAR", face.item.productionYear.map(String.init) ?? "–"), ("MINUTES", minutes), ("RATING", rating)]
    }
}

private struct Stat: View {
    let name: String
    let value: String

    var body: some View {
        VStack(spacing: 1) {
            Text(name).font(Theme.Font.cardStat).foregroundStyle(Theme.Palette.brass)
            Text(value).font(Theme.Font.cardFigure).foregroundStyle(Theme.Palette.textPrimary)
        }
        .frame(maxWidth: .infinity)
        .frame(height: 44)
        .background(Theme.Palette.surfaceRaised, in: Chamfer(cut: Theme.Radius.control))
        .overlay { Chamfer(cut: Theme.Radius.control).stroke(Theme.Palette.brass.opacity(0.5)) }
    }
}

/// A card with two opposite corners cut off.
struct Chamfer: Shape {
    var cut = Theme.Art.unitChamfer

    func path(in rect: CGRect) -> Path {
        Path { path in
            path.addLines([
                CGPoint(x: rect.minX + cut, y: rect.minY), CGPoint(x: rect.maxX, y: rect.minY),
                CGPoint(x: rect.maxX, y: rect.maxY - cut), CGPoint(x: rect.maxX - cut, y: rect.maxY),
                CGPoint(x: rect.minX, y: rect.maxY), CGPoint(x: rect.minX, y: rect.minY + cut),
            ])
            path.closeSubpath()
        }
    }
}
