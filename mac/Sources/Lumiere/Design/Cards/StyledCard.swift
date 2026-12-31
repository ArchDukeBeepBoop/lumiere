import SwiftUI
import LumiereKit

/// A title drawn as the object its library calls for. See `CardStyle`.
///
/// Every one is made from the poster, never a landscape picture, which 267 titles
/// do not have: as wide cards they came up empty (2026-12-24). All are one size.
struct StyledCard: View {
    let entry: LibraryEntry
    let style: CardStyle
    var counts: ShowCounts?
    var members: [LibraryEntry] = []
    let serverURL: URL
    let pipeline: ImagePipeline
    var metadata: MetadataActions?

    @State private var isHovering = false
    @State private var colour = PosterColour()
    @Environment(\.displayScale) private var scale
    @Environment(\.folderLibraryIds) private var folderLibraryIds
    @Environment(\.animeLibraryIds) private var animeLibraryIds
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage("titleStyle") private var titleStyle: TitleStyle = .metadataTitle
    @AppStorage(Preference.ratingsOnTiles.name) private var showsRating = Preference.ratingsOnTiles.defaultValue
    @AppStorage(Preference.roomLook.name) private var roomLook = Preference.roomLook.defaultValue
    @AppStorage(Preference.roomHidesTitles.name) private var roomHidesTitles = Preference.roomHidesTitles.defaultValue

    var body: some View {
        drawn
            .frame(width: Theme.Art.ticketWidth, height: Theme.Art.ticketHeight)
            .keyboardCard(id: entry.id, cornerRadius: corner)
            .tvLift(corner: corner, size: Theme.Art.cardSize)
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
            .task(id: request) { colour = await PosterColour.read(request, pipeline) }
            .accessibilityElement(children: .ignore)
            .accessibilityLabel([title, facts, entry.item.incompleteNote].compactMap { $0 }.joined(separator: ", "))
    }

    @ViewBuilder
    private var drawn: some View {
        switch style {
        case .volume: VolumeCard(face: face)
        case .cel: CelCard(face: face)
        case .tape: TapeCard(face: face)
        case .unit: UnitCard(face: face)
        case .box: BoxSetCard(face: face)
        case .ticket, .poster: TicketCard(face: face)
        }
    }

    private var corner: CGFloat {
        style == .ticket || style == .poster ? Theme.Radius.posterLarge : Theme.Radius.badge
    }

    private func endHover() {
        guard isHovering else { return }
        isHovering = false
        HomeAmbient.shared.hover(entry, false)
    }

    private var face: CardFace {
        CardFace(entry: entry, title: title, facts: facts,
                 rating: showsRating ? Rating.starred(entry.item.communityRating) : nil,
                 counts: counts?.following(entry), members: members, colour: colour, request: request,
                 serverURL: serverURL, pipeline: pipeline, isHovering: isHovering, wordsShown: wordsShown)
    }

    private var request: ImageRequest? {
        .poster(for: entry, serverURL: serverURL, width: Theme.Art.cardPosterWidth, scale: scale)
    }

    private var title: String {
        if entry.item.itemType == .episode, let series = entry.item.seriesName { return series }
        return FolderTitle.title(for: entry, style: titleStyle, folderLibraryIds: folderLibraryIds)
    }

    private var facts: String? {
        if entry.item.itemType == .episode, let code = entry.item.episodeCode() { return code }
        if entry.item.itemType == .series, let counts { return counts.following(entry).line }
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
