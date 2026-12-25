import SwiftUI
import LumiereKit

/// A title as a cinema ticket: the whole poster is the stub, then the
/// perforation, then what you need to decide — the name, the facts and a few
/// lines of the story — on stock coloured by the poster.
///
/// It lies on its side without needing a landscape picture, which 267 titles do
/// not have: as wide cards they came up empty (2026-12-24).
struct TicketCard: View {
    let entry: LibraryEntry
    let serverURL: URL
    let pipeline: ImagePipeline
    var metadata: MetadataActions?

    @State private var isHovering = false
    @Environment(\.displayScale) private var scale
    @Environment(\.folderLibraryIds) private var folderLibraryIds
    @Environment(\.animeLibraryIds) private var animeLibraryIds
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage("titleStyle") private var titleStyle: TitleStyle = .metadataTitle
    @AppStorage("showsUnwatchedBadges") private var showsUnwatchedBadges = true
    @AppStorage(Preference.roomLook.name) private var roomLook = Preference.roomLook.defaultValue
    @AppStorage(Preference.roomHidesTitles.name) private var roomHidesTitles = Preference.roomHidesTitles.defaultValue

    private var size: CGSize { CGSize(width: Theme.Art.ticketWidth, height: Theme.Art.ticketHeight) }
    private var stub: CGFloat { Theme.Art.ticketHeight * Theme.Art.posterAspect }
    private var shape: TicketShape { TicketShape(tear: stub) }

    var body: some View {
        HStack(spacing: 0) {
            poster
            // Same rule as a poster's title in the private room. See `RoomLook`.
            words.opacity(wordsShown ? 1 : 0)
        }
        .frame(width: size.width, height: size.height)
        .modifier(PosterTint(request: request, pipeline: pipeline))
        .overlay { Perforation(tear: stub).stroke(Theme.Palette.borderStrong, style: Perforation.dashes) }
        .clipShape(shape)
        .keyboardCard(id: entry.id, cornerRadius: Theme.Radius.posterLarge)
        .tvLift(corner: Theme.Radius.posterLarge, size: size)
        // Zero when idle, as `PosterCard`: a shadow left in place costs a buffer a card.
        .shadow(color: isHovering ? Theme.Palette.cardShadow : .clear,
                radius: isHovering ? Theme.Elevation.hoverShadow : 0,
                y: isHovering ? Theme.Elevation.hoverShadowY : 0)
        .scaleEffect(isHovering ? Theme.Elevation.hoverScale : 1)
        .animation(Theme.Motion.hover, value: isHovering)
        .modifier(MetadataContextMenu(actions: metadata))
        .contentShape(Rectangle())
        .onHover { isHovering = $0; HomeAmbient.shared.hover(entry, $0) }
        .onChange(of: HoverReset.shared.epoch) { endHover() }
        .accessibilityElement(children: .ignore)
        .accessibilityLabel([title, facts].compactMap { $0 }.joined(separator: ", "))
    }

    private func endHover() {
        guard isHovering else { return }
        isHovering = false
        HomeAmbient.shared.hover(entry, false)
    }

    private var request: ImageRequest? {
        .poster(for: entry, serverURL: serverURL, width: stub, scale: scale)
    }

    private var poster: some View {
        Group {
            if let request {
                RemoteImage(request: request, pipeline: pipeline)
            } else {
                GeneratedThumb(title: title, subtitle: nil)
            }
        }
        .frame(width: stub, height: size.height)
        .coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHovering)
        .overlay(alignment: .bottom) { progress }
        .overlay(alignment: .topLeading) { unwatched }
        .clipped()
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: Theme.Space.xs) {
            Text(title)
                .font(Theme.Font.ticketTitle)
                .foregroundStyle(Theme.Palette.textPrimary)
                .lineLimit(2)
            if let facts {
                Text(facts)
                    .font(Theme.Font.captionLarge)
                    .foregroundStyle(Theme.Palette.textSecondary)
                    .lineLimit(1)
            }
            if let story = entry.item.overview, !story.isEmpty {
                Text(story)
                    .font(Theme.Font.captionLarge)
                    .foregroundStyle(Theme.Palette.textSecondary)
                    .lineLimit(5)
                    .padding(.top, Theme.Space.xs)
            }
            Spacer(minLength: 0)
        }
        .multilineTextAlignment(.leading)
        .padding(Theme.Space.lg)
        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }

    @ViewBuilder
    private var progress: some View {
        if let progress = entry.progress {
            ZStack(alignment: .leading) {
                Rectangle().fill(Theme.Palette.onArtwork)
                Rectangle().fill(Theme.Palette.accent).frame(width: stub * progress)
            }
            .frame(height: 3)
        }
    }

    /// On the outer edge: the notch takes the poster's other corner.
    @ViewBuilder
    private var unwatched: some View {
        if showsUnwatchedBadges, entry.showsUnwatchedMarker {
            UnwatchedCorner()
                .fill(Theme.Palette.unwatched)
                .frame(width: 22, height: 22)
                .scaleEffect(x: -1)
        }
    }

    private var title: String {
        if entry.item.itemType == .episode, let series = entry.item.seriesName { return series }
        return FolderTitle.title(for: entry, style: titleStyle, folderLibraryIds: folderLibraryIds)
    }

    private var facts: String? {
        if entry.item.itemType == .episode, let code = entry.item.episodeCode() { return code }
        let kind = MetadataLine.kind(
            for: entry.item, isAnimeLibrary: entry.item.libraryId.map(animeLibraryIds.contains) ?? false)
        return MetadataLine.cardLine(for: entry, kind: kind, studio: MetadataLine.primaryStudio(entry.item))
            ?? TitleFormatter.subtitle(for: entry.item, style: titleStyle)
    }

    private var wordsShown: Bool {
        RoomLook.showsTitle(inRoom: app?.isShowingPrivateLibraries == true,
                            look: RoomLook(rawValue: roomLook) ?? .discreet,
                            hidesTitles: roomHidesTitles, isHovering: isHovering)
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
