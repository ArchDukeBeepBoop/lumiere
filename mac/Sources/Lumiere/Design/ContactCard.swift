import SwiftUI
import LumiereKit

/// A show as a contact sheet: its whole cover, then its episodes as frames, on
/// stock coloured by the cover. The cover opens the show; a frame plays.
///
/// The private room's answer to the ticket. Its shows are a few episodes long and
/// are chosen by what is in them, which the frames say and a synopsis does not.
struct ContactCard: View {
    let entry: LibraryEntry
    /// Nil while it is read, and for a title with no episodes: the cover alone.
    let sheet: ContactSheet?
    let serverURL: URL
    let pipeline: ImagePipeline
    let onPlay: (String) -> Void
    let metadata: (LibraryEntry) -> MetadataActions?

    @State private var isHovering = false
    @Environment(\.displayScale) private var scale
    @Environment(\.folderLibraryIds) private var folderLibraryIds
    @Environment(\.animeLibraryIds) private var animeLibraryIds
    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage("titleStyle") private var titleStyle: TitleStyle = .metadataTitle
    @AppStorage(Preference.roomLook.name) private var roomLook = Preference.roomLook.defaultValue
    @AppStorage(Preference.roomHidesTitles.name) private var roomHidesTitles = Preference.roomHidesTitles.defaultValue

    private static let gap = Theme.Space.sm
    private static var coverSize: CGSize {
        CGSize(width: Theme.Art.contactCoverHeight * Theme.Art.posterAspect, height: Theme.Art.contactCoverHeight)
    }

    static func width(_ sheet: ContactSheet?) -> CGFloat {
        coverSize.width + gap * 2 + CGFloat(sheet?.columns ?? 0) * (ContactFrame.size.width + gap)
    }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            HStack(alignment: .top, spacing: Self.gap) {
                cover
                if let sheet, !sheet.frames.isEmpty { frames(sheet) }
            }
            .padding(Self.gap)
            .modifier(PosterTint(request: request, pipeline: pipeline))
            .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.posterLarge, style: .continuous))
            .keyboardCard(id: entry.id, cornerRadius: Theme.Radius.posterLarge)
            // Zero when idle, as `PosterCard`. No scaling: the pointer is on its way to a frame.
            .shadow(color: isHovering ? Theme.Palette.cardShadow : .clear,
                    radius: isHovering ? Theme.Elevation.hoverShadow : 0,
                    y: isHovering ? Theme.Elevation.hoverShadowY : 0)
            words.opacity(wordsShown ? 1 : 0)
        }
        .frame(width: Self.width(sheet), alignment: .leading)
        .modifier(MetadataContextMenu(actions: metadata(entry)))
        .contentShape(Rectangle())
        .onHover { isHovering = $0; HomeAmbient.shared.hover(entry, $0) }
        .onChange(of: HoverReset.shared.epoch) { endHover() }
    }

    private func endHover() {
        guard isHovering else { return }
        isHovering = false
        HomeAmbient.shared.hover(entry, false)
    }

    private var request: ImageRequest? {
        .poster(for: entry, serverURL: serverURL, width: Self.coverSize.width, scale: scale)
    }

    private var cover: some View {
        Group {
            if let request {
                RemoteImage(request: request, pipeline: pipeline)
            } else {
                GeneratedThumb(title: title, subtitle: nil)
            }
        }
        .frame(width: Self.coverSize.width, height: Self.coverSize.height)
        .coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHovering)
        .incompleteMark(entry.item)
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.poster, style: .continuous))
    }

    /// Down each column, then across, as a sheet of negatives is read.
    private func frames(_ sheet: ContactSheet) -> some View {
        HStack(alignment: .top, spacing: Self.gap) {
            ForEach(0..<sheet.columns, id: \.self) { column in
                VStack(spacing: Self.gap) {
                    ForEach(sheet.frames.dropFirst(column * 2).prefix(2)) { episode in
                        ContactFrame(episode: episode, more: episode.id == sheet.frames.last?.id ? sheet.more : 0,
                                     libraryId: entry.item.libraryId, serverURL: serverURL, pipeline: pipeline,
                                     onPlay: { onPlay(episode.id) }, metadata: metadata(episode))
                    }
                    if sheet.hasSpace, column == sheet.columns - 1 { story }
                }
            }
        }
    }

    /// In the space an odd number of frames leaves.
    private var story: some View {
        Text(entry.item.overview ?? "")
            .font(Theme.Font.captionLarge)
            .foregroundStyle(Theme.Palette.textSecondary)
            .multilineTextAlignment(.leading)
            .padding(Theme.Space.xs)
            .frame(width: ContactFrame.size.width, height: ContactFrame.size.height, alignment: .topLeading)
            .opacity(wordsShown ? 1 : 0)
    }

    private var words: some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(title)
                .font(Theme.Font.cardTitleLarge)
                .foregroundStyle(Theme.Palette.textPrimary)
                .lineLimit(1)
                .truncationMode(.middle)
            CardCaption(text: facts, rating: entry.item.communityRating, isLarge: true)
        }
    }

    private var title: String {
        if entry.item.itemType == .episode, let series = entry.item.seriesName { return series }
        return FolderTitle.title(for: entry, style: titleStyle, folderLibraryIds: folderLibraryIds)
    }

    private var facts: String? {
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

/// One episode on the sheet: its still, its number and length, and where you are in it.
private struct ContactFrame: View {
    let episode: LibraryEntry
    /// Episodes after this one that the sheet has no room for.
    let more: Int
    let libraryId: String?
    let serverURL: URL
    let pipeline: ImagePipeline
    let onPlay: () -> Void
    let metadata: MetadataActions?

    static let size = CGSize(width: Theme.Art.contactFrameHeight * Theme.Art.thumbAspect,
                             height: Theme.Art.contactFrameHeight)

    @State private var isHovering = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        Button(action: onPlay) {
            still
                .frame(width: Self.size.width, height: Self.size.height)
                .coverHeldBack(libraryId: libraryId, isHovering: isHovering)
                .overlay { if isHovering { playDisc } }
                .overlay(alignment: .bottomLeading) {
                    HStack(alignment: .bottom, spacing: 0) {
                        label
                        IncompleteMark(item: episode.item).padding(.leading, -Theme.Space.sm)
                    }
                }
                .overlay(alignment: .topTrailing) { if more > 0 { chip("+\(more)") } }
                .overlay(alignment: .bottom) { progress }
                .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
                .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .modifier(MetadataContextMenu(actions: metadata))
        .onHover { isHovering = $0 }
        .onChange(of: HoverReset.shared.epoch) { isHovering = false }
        .accessibilityLabel("Play episode \(facts)")
    }

    @ViewBuilder
    private var still: some View {
        if let tag = episode.item.primaryTag {
            RemoteImage(request: ImageRequest(
                serverURL: serverURL, itemId: episode.id, kind: .primary, tag: tag,
                displayWidth: Self.size.width, aspectRatio: Theme.Art.thumbAspect, screenScale: scale
            ), pipeline: pipeline)
        } else {
            Theme.Palette.artworkPlaceholder
        }
    }

    private var playDisc: some View {
        Image(systemName: "play.fill")
            .font(Theme.Font.playLabel)
            .foregroundStyle(Theme.Palette.onPlayerChrome)
            .padding(Theme.Space.md)
            .background(Theme.Palette.onArtworkStrong, in: Circle())
    }

    private var label: some View {
        HStack(spacing: Theme.Space.xs) {
            if episode.isPlayed { Image(systemName: "checkmark") }
            Text(facts)
        }
        .modifier(FrameChip())
    }

    private func chip(_ text: String) -> some View { Text(text).modifier(FrameChip()) }

    /// "2 · 23 min", "2 · 9m left"; later seasons with their code, "S2E1".
    private var facts: String {
        let item = episode.item
        let number = (item.parentIndexNumber ?? 1) > 1 ? item.episodeCode() : item.indexNumber.map(String.init)
        let length = episode.remainingText ?? item.runtimeSeconds.flatMap { $0 > 0 ? WideCard.length($0) : nil }
        return [number, length].compactMap { $0 }.joined(separator: " · ")
    }

    @ViewBuilder
    private var progress: some View {
        if let progress = episode.progress {
            ZStack(alignment: .leading) {
                Rectangle().fill(Theme.Palette.onArtwork)
                Rectangle().fill(Theme.Palette.accent).frame(width: Self.size.width * progress)
            }
            .frame(height: 3)
        }
    }
}

/// Small words on a still.
private struct FrameChip: ViewModifier {
    func body(content: Content) -> some View {
        content
            .font(Theme.Font.badge.monospacedDigit())
            .foregroundStyle(Theme.Palette.onArtworkText)
            .padding(.horizontal, Theme.Space.xs + 2)
            .padding(.vertical, Theme.Space.xxs)
            .background(Theme.Palette.onArtworkStrong, in: RoundedRectangle(cornerRadius: Theme.Radius.badge))
            .padding(Theme.Space.sm)
    }
}
