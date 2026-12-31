import SwiftUI
import LumiereKit

/// What Continue Watching's still is drawn as: a frame of film, or a ticket torn
/// where you stopped. See `ProgressLook`.
struct StillFinish: ViewModifier {
    enum Edge { case plain, film, torn }

    let edge: Edge
    let entry: LibraryEntry
    let width: CGFloat

    func body(content: Content) -> some View {
        switch edge {
        case .plain:
            content
        case .film:
            VStack(spacing: 0) {
                SprocketHoles().fill(Theme.Palette.filmHole).frame(height: Theme.Art.filmEdge)
                content
                SprocketHoles().fill(Theme.Palette.filmHole).frame(height: Theme.Art.filmEdge)
            }
            .frame(width: width)
            .background(Theme.Palette.filmBase)
        case .torn:
            content
                .clipShape(TornHalf(tear: tear, isKept: true))
                .background {
                    TornHalf(tear: tear, isKept: false)
                        .stroke(Theme.Palette.textMuted, style: Perforation.dashes)
                }
                .overlay(alignment: .trailing) { left }
        }
    }

    private var tear: CGFloat { ProgressLook.tear(at: entry.progress) }

    private var left: some View {
        Text(entry.remainingText ?? "")
            .font(Theme.Font.cardFigure)
            .foregroundStyle(Theme.Palette.textSecondary)
            .multilineTextAlignment(.center)
            .padding(.horizontal, Theme.Space.sm)
            .frame(width: width * (1 - tear) - Theme.Art.tornGap)
    }
}

/// A row of holes, whole ones only, the same margin at both ends.
struct SprocketHoles: Shape {
    func path(in rect: CGRect) -> Path {
        let hole = Theme.Art.filmHole, pitch = Theme.Art.filmHolePitch
        let count = Int((rect.width - hole.width) / pitch) + 1
        guard count > 0, rect.width > hole.width else { return Path() }
        let start = rect.minX + (rect.width - (CGFloat(count - 1) * pitch + hole.width)) / 2
        return Path { path in
            for index in 0..<count {
                path.addRoundedRect(
                    in: CGRect(x: start + CGFloat(index) * pitch, y: rect.midY - hole.height / 2,
                               width: hole.width, height: hole.height),
                    cornerSize: CGSize(width: 2, height: 2))
            }
        }
    }
}

/// One half of a torn ticket: the kept half ends in teeth, and the other begins with them.
struct TornHalf: Shape {
    let tear: CGFloat
    let isKept: Bool

    func path(in rect: CGRect) -> Path {
        let teeth = Theme.Art.tornTeeth, tooth = Theme.Art.tornTooth
        let line = rect.minX + rect.width * tear + (isKept ? 0 : Theme.Art.tornGap)
        // The outline is drawn on its edge, so it is kept inside by its own width.
        let rect = isKept ? rect : rect.insetBy(dx: 0, dy: 1)
        let outer = isKept ? rect.minX : rect.maxX - 1
        let corner = CGSize(width: (isKept ? 1 : -1) * Theme.Radius.posterLarge, height: Theme.Radius.posterLarge)
        return Path { path in
            path.move(to: CGPoint(x: outer + corner.width, y: rect.minY))
            for index in 0...teeth {
                path.addLine(to: CGPoint(x: line + (index.isMultiple(of: 2) ? tooth : -tooth),
                                         y: rect.minY + rect.height * CGFloat(index) / CGFloat(teeth)))
            }
            path.addLine(to: CGPoint(x: outer + corner.width, y: rect.maxY))
            path.addQuadCurve(to: CGPoint(x: outer, y: rect.maxY - corner.height), control: CGPoint(x: outer, y: rect.maxY))
            path.addLine(to: CGPoint(x: outer, y: rect.minY + corner.height))
            path.addQuadCurve(to: CGPoint(x: outer + corner.width, y: rect.minY), control: CGPoint(x: outer, y: rect.minY))
            path.closeSubpath()
        }
    }
}
