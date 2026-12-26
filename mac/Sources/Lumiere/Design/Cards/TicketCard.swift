import SwiftUI
import LumiereKit

/// A title as a cinema ticket: the whole poster is the stub, then the
/// perforation, then what you need to decide: the name, the facts and a few
/// lines of the story, on stock coloured by the poster.
struct TicketCard: View {
    let face: CardFace

    private var stub: CGFloat { Theme.Art.cardPosterWidth }

    var body: some View {
        HStack(spacing: 0) {
            face.poster()
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                face.heading()
                face.caption()
                face.synopsis(lines: 5).padding(.top, Theme.Space.xs)
                Spacer(minLength: 0)
            }
            .padding(Theme.Space.lg)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            .cardWords(face)
        }
        .background { face.colour.stock }
        .overlay { Perforation(tear: stub).stroke(Theme.Palette.borderStrong, style: Perforation.dashes) }
        .clipShape(TicketShape(tear: stub))
    }
}

/// A rounded card with a half-round notch above and below the tear line.
struct TicketShape: Shape {
    let tear: CGFloat

    func path(in rect: CGRect) -> Path {
        let radius = Theme.Art.ticketNotch
        var notches = Path()
        for y in [rect.minY, rect.maxY] {
            notches.addEllipse(in: CGRect(x: rect.minX + tear - radius, y: y - radius,
                                          width: radius * 2, height: radius * 2))
        }
        return Path(roundedRect: rect, cornerRadius: Theme.Radius.posterLarge, style: .continuous)
            .subtracting(notches)
    }
}

/// The dashed line a ticket tears along.
private struct Perforation: Shape {
    static let dashes = StrokeStyle(lineWidth: 1.5, dash: [4, 4])
    let tear: CGFloat

    func path(in rect: CGRect) -> Path {
        Path { path in
            let inset = Theme.Art.ticketNotch + Theme.Space.xs
            path.move(to: CGPoint(x: rect.minX + tear, y: rect.minY + inset))
            path.addLine(to: CGPoint(x: rect.minX + tear, y: rect.maxY - inset))
        }
    }
}
