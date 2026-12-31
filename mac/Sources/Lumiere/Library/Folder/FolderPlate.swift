import LumiereKit
import SwiftUI

/// A folder as the stills in it, on card of their colour, with its name on the tab. The more it holds, the wider it is.
///
/// A still can be played from here; a click anywhere else opens the folder.
struct FolderPlate: View {
    let entry: LibraryEntry
    let held: FolderContents
    /// Of the large still. See `WallRows`.
    let height: CGFloat
    let serverURL: URL
    let pipeline: ImagePipeline
    let name: (LibraryEntry) -> String
    /// Nil while selecting, when a click only selects.
    let onPlay: ((LibraryEntry) -> Void)?

    @State private var colour = PosterColour()
    @State private var pointed: LibraryEntry?
    @State private var isHovering = false
    @Environment(\.displayScale) private var scale

    private static let gap = Theme.Space.sm
    private static let ratio = Theme.Art.thumbAspect

    /// How many columns of small stills stand beside the large one.
    private static func columns(_ prints: Int) -> Int { prints / 2 }

    static func tile(_ held: FolderContents) -> WallRows.Tile {
        let columns = CGFloat(columns(held.prints.count))
        // A column is two stills high with a gap between them, so its width is half of the large one's less half a gap.
        return .init(aspect: ratio * (1 + columns / 2), fixed: gap * 2 + columns * (gap - gap / 2 * ratio))
    }

    private var width: CGFloat { Self.tile(held).width(height) }
    private var corner: CGFloat { Theme.Radius.card }

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            VStack(alignment: .leading, spacing: 0) {
                tab
                sheet
                    .padding(Self.gap)
                    .frame(width: width, alignment: .leading)
                    .background { colour.stock }
                    .clipShape(UnevenRoundedRectangle(topLeadingRadius: 0, bottomLeadingRadius: corner,
                                                      bottomTrailingRadius: corner, topTrailingRadius: corner, style: .continuous))
            }
            .shadow(color: isHovering ? Theme.Palette.cardShadow : .clear, radius: isHovering ? Theme.Elevation.hoverShadow : 0,
                    y: isHovering ? Theme.Elevation.hoverShadowY : 0)
            words
        }
        .frame(width: width, alignment: .leading)
        .contentShape(Rectangle())
        .onHover { isHovering = $0; if !$0 { pointed = nil } }
        .onChange(of: HoverReset.shared.epoch) { (isHovering, pointed) = (false, nil) }
        .task(id: request) { colour = await PosterColour.read(request, pipeline) }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(entry.item.name), \(held.summary)")
    }

    private var request: ImageRequest? { held.prints.first.flatMap { FolderPrint.request($0, serverURL, height * Self.ratio, scale) } }

    private var tab: some View {
        Text(entry.item.name)
            .font(Theme.Font.cardTitleLarge)
            .foregroundStyle(Theme.Palette.textPrimary)
            .lineLimit(1)
            .truncationMode(.middle)
            .padding(.horizontal, Theme.Space.md)
            .frame(minWidth: Theme.Space.xxxl, minHeight: Theme.Art.folderTab, alignment: .leading)
            .padding(.top, Theme.Space.xxs)
        .background { colour.stock }
        .clipShape(UnevenRoundedRectangle(topLeadingRadius: corner, topTrailingRadius: corner, style: .continuous))
            // Never the whole width: it would not look like a tab.
            .frame(maxWidth: width - Theme.Space.xxl, alignment: .leading)
    }

    @ViewBuilder
    private var sheet: some View {
        if let first = held.prints.first {
            let small = (height - Self.gap) / 2
            HStack(alignment: .top, spacing: Self.gap) {
                print(first, height, width: height * Self.ratio)
                ForEach(0..<Self.columns(held.prints.count), id: \.self) { column in
                    let pair = held.prints.dropFirst(1 + column * 2).prefix(2)
                    VStack(spacing: Self.gap) {
                        // One alone fills the column, cut to its middle.
                        ForEach(pair) { print($0, pair.count == 1 ? height : small, width: small * Self.ratio) }
                    }
                }
            }
        } else {
            nothingToShow
        }
    }

    private func print(_ video: LibraryEntry, _ height: CGFloat, width: CGFloat) -> some View {
        FolderPrint(entry: video, size: CGSize(width: width, height: height), serverURL: serverURL, pipeline: pipeline,
                    onPlay: onPlay.map { play in { play(video) } }, pointed: $pointed)
    }

    private var nothingToShow: some View {
        Image(systemName: "folder")
            .font(.system(size: height * 0.4, weight: .light))
            .foregroundStyle(Theme.Palette.textMuted)
            .frame(width: height * Self.ratio, height: height)
    }

    /// What is in the folder, or the name of the still under the pointer.
    private var words: some View {
        Text(pointed.map(name) ?? held.summary)
            .font(Theme.Font.captionLarge)
            .foregroundStyle(pointed == nil ? Theme.Palette.textMuted : Theme.Palette.textPrimary)
            .lineLimit(1)
            .truncationMode(.middle)
            .padding(.leading, Theme.Space.xs)
    }
}

/// One still on a folder.
struct FolderPrint: View {
    let entry: LibraryEntry
    let size: CGSize
    let serverURL: URL
    let pipeline: ImagePipeline
    let onPlay: (() -> Void)?
    @Binding var pointed: LibraryEntry?
    @Environment(\.displayScale) private var scale

    /// The whole still's, where only its middle is shown.
    private var width: CGFloat { size.height * Theme.Art.thumbAspect }
    private var isPointed: Bool { pointed?.id == entry.id }

    var body: some View {
        RemoteImage(request: Self.request(entry, serverURL, width, scale), pipeline: pipeline)
            .frame(width: size.width, height: size.height)
            .coverHeldBack(libraryId: entry.item.libraryId, isHovering: isPointed)
            .incompleteMark(entry.item)
            .overlay { if isPointed, let onPlay { disc(onPlay) } }
            .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.control, style: .continuous))
            .onHover { inside in
                if inside { pointed = entry } else if isPointed { pointed = nil }
            }
    }

    /// Smaller than `PlayDisc`, so that a small still keeps room for a click that opens the folder.
    private func disc(_ play: @escaping () -> Void) -> some View {
        Button(action: play) {
            Image(systemName: "play.fill")
                .font(Theme.Glyph.sm())
                .foregroundStyle(Theme.Palette.onPlayerChrome)
                .frame(width: 30, height: 30)
                .background(Theme.Palette.onArtworkStrong, in: Circle())
                .contentShape(Circle())
        }
        .buttonStyle(.plain)
        .labelledHelp("Play \(entry.item.name)")
    }

    static func request(_ entry: LibraryEntry, _ serverURL: URL, _ width: CGFloat, _ scale: CGFloat) -> ImageRequest? {
        .backdrop(for: entry, serverURL: serverURL, width: width, scale: scale, primaryIsWide: true)
    }
}
