import SwiftUI
import LumiereKit

/// An episode not opened yet, drawn unlike the one you stopped in. See `ProgressLook`.
struct UpNextCard: View {
    enum Style { case poster, ticket, slate, row }

    let entry: LibraryEntry
    let style: Style
    let serverURL: URL
    let pipeline: ImagePipeline
    var metadata: MetadataActions?
    var isNew = false
    let onPlay: () -> Void

    @State private var isHovering = false
    @Environment(\.displayScale) private var scale
    @Environment(\.folderLibraryIds) private var folderLibraryIds
    @AppStorage("titleStyle") private var titleStyle: TitleStyle = .metadataTitle

    var body: some View {
        drawn
            .modifier(MetadataContextMenu(actions: metadata))
            .contentShape(Rectangle())
            .onHover { isHovering = $0; HomeAmbient.shared.hover(entry, $0) }
            .onChange(of: HoverReset.shared.epoch) { isHovering = false }
            .accessibilityElement(children: .combine)
            .accessibilityLabel([title, code, episodeName, length, entry.item.incompleteNote].compactMap { $0 }.joined(separator: ", "))
    }

    @ViewBuilder
    private var drawn: some View {
        switch style {
        case .poster: posterCard
        case .ticket: ticket
        case .slate: slate
        case .row: row
        }
    }

    // MARK: Shapes

    private var posterCard: some View {
        let picture = CGSize(width: Theme.Art.shelfPosterWidth, height: Theme.Art.shelfPosterWidth / Theme.Art.posterAspect)
        let size = CGSize(width: picture.width, height: picture.height + Theme.Art.nextBand)
        return VStack(alignment: .leading, spacing: Theme.Space.sm) {
            // Under the poster, not over it: a poster's own name is often at its foot.
            VStack(spacing: 0) {
                poster(picture).overlay { disc }
                band
            }
                .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.posterLarge, style: .continuous))
                .modifier(lift(Theme.Radius.posterLarge, size))
            VStack(alignment: .leading, spacing: 2) {
                heading(Theme.Palette.textPrimary)
                caption(Theme.Palette.textMuted)
            }
        }
        .frame(width: size.width)
    }

    private var band: some View {
        Text(code ?? length ?? "")
            .font(Theme.Font.cardBand)
            .foregroundStyle(Theme.Palette.onLabel)
            .lineLimit(1)
            .frame(maxWidth: .infinity)
            .frame(height: Theme.Art.nextBand)
            .background(Theme.Palette.label)
    }

    private var ticket: some View {
        let tear = Theme.Art.ticketWidth - Theme.Art.nextStub
        return HStack(spacing: 0) {
            poster(CGSize(width: Theme.Art.cardPosterWidth, height: Theme.Art.ticketHeight)).overlay { disc }
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                heading(Theme.Palette.onLabel, lines: 2)
                caption(Theme.Palette.onLabelSoft, lines: 2)
                Text(entry.item.overview ?? "")
                    .font(Theme.Font.captionLarge).foregroundStyle(Theme.Palette.onLabelSoft).lineLimit(5)
                    .padding(.top, Theme.Space.xs)
                Spacer(minLength: 0)
            }
            .multilineTextAlignment(.leading)
            .padding(Theme.Space.md)
            .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            VStack(spacing: Theme.Space.xs) {
                ForEach(boxes.prefix(2), id: \.label) { box in
                    Text(box.label).font(Theme.Font.cardStat).foregroundStyle(Theme.Palette.onLabelSoft)
                    Text(String(box.figure)).font(Theme.Font.cardFigure).foregroundStyle(Theme.Palette.onLabel)
                }
            }
            .frame(width: Theme.Art.nextStub)
        }
        .frame(width: Theme.Art.ticketWidth, height: Theme.Art.ticketHeight)
        .background(Theme.Palette.label)
        .overlay { Perforation(tear: tear).stroke(Theme.Palette.onLabelSoft, style: Perforation.dashes) }
        .clipShape(TicketShape(tear: tear))
        .modifier(lift(Theme.Radius.posterLarge, Theme.Art.cardSize))
    }

    private var slate: some View {
        VStack(alignment: .leading, spacing: 0) {
            ClapperStripes().fill(Theme.Palette.label)
                .frame(height: Theme.Art.slateArm)
                .background(Theme.Palette.filmBase)
                .clipped()
            still(Theme.Art.slateWidth).overlay { disc }
            HStack(spacing: 0) {
                ForEach(boxes, id: \.label) { box in
                    VStack(spacing: 2) {
                        Text(box.label).font(Theme.Font.cardStat).foregroundStyle(Theme.Palette.textMuted)
                        Text(String(box.figure)).font(Theme.Font.cardFigure).foregroundStyle(Theme.Palette.textPrimary)
                    }
                    .frame(maxWidth: .infinity)
                }
            }
            .padding(.vertical, Theme.Space.sm)
            Rectangle().fill(Theme.Palette.border).frame(height: 1)
            VStack(alignment: .leading, spacing: 2) {
                heading(Theme.Palette.textPrimary)
                caption(Theme.Palette.textMuted)
            }
            .padding(Theme.Space.md)
        }
        .frame(width: Theme.Art.slateWidth)
        .background(Theme.Palette.surface)
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.poster, style: .continuous))
        .modifier(lift(Theme.Radius.poster, CGSize(width: Theme.Art.slateWidth, height: Theme.Art.slateWidth)))
    }

    private var row: some View {
        HStack(spacing: Theme.Space.md) {
            still(Theme.Art.programmeStill)
                .overlay { disc }
                .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
            VStack(alignment: .leading, spacing: 2) {
                heading(Theme.Palette.textPrimary)
                caption(Theme.Palette.textMuted)
            }
            Spacer(minLength: 0)
            Text(code ?? "").font(Theme.Font.cardBand).foregroundStyle(Theme.Palette.textSecondary).fixedSize()
        }
        .padding(Theme.Space.xs)
        .frame(width: Theme.Art.continueCardWidth)
        .background(isHovering ? Theme.Palette.surfaceRaised : .clear,
                    in: RoundedRectangle(cornerRadius: Theme.Radius.poster, style: .continuous))
        .keyboardCard(id: entry.id, cornerRadius: Theme.Radius.poster)
    }

    // MARK: Parts

    private func lift(_ corner: CGFloat, _ size: CGSize) -> UpNextLift {
        UpNextLift(id: entry.id, corner: corner, size: size, isHovering: isHovering)
    }

    private func poster(_ size: CGSize) -> some View {
        Group {
            if let request = ImageRequest.poster(for: entry, serverURL: serverURL, width: size.width, scale: scale) {
                RemoteImage(request: request, pipeline: pipeline)
            } else {
                GeneratedThumb(title: title, subtitle: nil)
            }
        }
        .frame(width: size.width, height: size.height)
        .coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHovering)
        .incompleteMark(entry.item)
        .clipped()
    }

    private func still(_ width: CGFloat) -> some View {
        StillArtwork(entry: entry, serverURL: serverURL, pipeline: pipeline, width: width,
                     preferSeriesThumb: true, title: title, detail: nil)
            .coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHovering)
            .incompleteMark(entry.item)
            .clipped()
    }

    @ViewBuilder
    private var disc: some View {
        if isHovering { PlayDisc(isLarge: style == .poster, action: onPlay) }
    }

    private func heading(_ colour: Color, lines: Int = 1) -> some View {
        Text(title).font(Theme.Font.cardTitleLarge).foregroundStyle(colour).lineLimit(lines)
    }

    private func caption(_ colour: Color, lines: Int = 1) -> some View {
        let words = Text([episodeName, style == .slate ? nil : length].compactMap { $0 }.joined(separator: " · "))
        return (isNew ? Text("New · ").bold() + words : words)
            .font(Theme.Font.captionLarge).foregroundStyle(colour).lineLimit(lines)
    }

    // MARK: Words

    private var title: String {
        if entry.item.itemType == .episode, let series = entry.item.seriesName { return series }
        return FolderTitle.title(for: entry, style: titleStyle, folderLibraryIds: folderLibraryIds)
    }
    private var code: String? { entry.item.itemType == .episode ? entry.item.episodeCode() : nil }
    private var episodeName: String? { entry.item.itemType == .episode ? entry.item.name : nil }
    private var length: String? {
        entry.item.runtimeSeconds.flatMap { $0 >= 30 ? WideCard.length($0) : nil }
    }
    private var boxes: [ProgressLook.Box] { ProgressLook.slate(for: entry.item) }
}

/// The hover every card on Home has, for one that is not a poster or a still.
private struct UpNextLift: ViewModifier {
    let id: String
    let corner: CGFloat
    let size: CGSize
    let isHovering: Bool

    func body(content: Content) -> some View {
        content
            .keyboardCard(id: id, cornerRadius: corner)
            .tvLift(corner: corner, size: size)
            .shadow(color: isHovering ? Theme.Palette.cardShadow : .clear,
                    radius: isHovering ? Theme.Elevation.hoverShadow : 0,
                    y: isHovering ? Theme.Elevation.hoverShadowY : 0)
            .scaleEffect(isHovering ? Theme.Elevation.hoverScale : 1)
            .animation(Theme.Motion.hover, value: isHovering)
    }
}

/// The slanted stripes along a clapperboard's arm.
struct ClapperStripes: Shape {
    func path(in rect: CGRect) -> Path {
        let stripe = rect.height
        return Path { path in
            var x = rect.minX - stripe
            while x < rect.maxX {
                path.addLines([CGPoint(x: x + stripe / 2, y: rect.minY), CGPoint(x: x + stripe * 1.5, y: rect.minY),
                               CGPoint(x: x + stripe, y: rect.maxY), CGPoint(x: x, y: rect.maxY)])
                path.closeSubpath()
                x += stripe * 2
            }
        }
    }
}
