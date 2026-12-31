import SwiftUI
import LumiereKit

/// The list layout: one row per item, the way Finder's list view reads.
///
/// Split from the wall for the project's 300-line rule. What a list is *for* here
/// is long names: these libraries are full of files whose titles differ in their
/// last few characters, and under a tile every one of them truncates to the same
/// dozen words. A row gives the name the whole window.
extension FolderBrowserView {

    var listContent: some View {
        ScrollViewReader { proxy in
            bringingIntoView(proxy, row: pointedOut, keepingPlace(ScrollView {
                LazyVStack(alignment: .leading, spacing: 0) {
                    heading.padding(.horizontal, Theme.Space.lg).padding(.top, Theme.Space.sm)
                    listHeader
                    Divider()
                    ForEach(arranged) { entry in
                        listRow(entry).overlay { pointer(to: entry, inRow: true) }
                        Divider().padding(.leading, Self.stillWidth + Theme.Space.lg * 2)
                    }
                }
                .padding(.vertical, Theme.Space.sm)
            }))
            .overlay(alignment: .trailing) { rail(proxy) }
        }
    }

    static let stillWidth: CGFloat = 64
    private static let lengthWidth: CGFloat = 90
    private static let addedWidth: CGFloat = 100

    /// The columns' names. A click puts the list in that order.
    private var listHeader: some View {
        HStack(spacing: Theme.Space.sm) {
            order(.name, "Name").padding(.leading, Self.stillWidth + Theme.Space.sm)
            Spacer(minLength: Theme.Space.md)
            order(.longest, "Length").frame(width: Self.lengthWidth, alignment: .trailing)
            order(.newest, "Added").frame(width: Self.addedWidth, alignment: .trailing)
        }
        .padding(.leading, Theme.Space.lg)
        .padding(.trailing, Theme.Space.xxl)
        .padding(.vertical, Theme.Space.sm)
    }

    private func order(_ by: FolderArrangement, _ title: String) -> some View {
        Button(title) { arrange(by: by) }
            .buttonStyle(.plain)
            .font(Theme.Font.badge)
            .foregroundStyle(arrangement == by ? Theme.Palette.accent : Theme.Palette.textMuted)
            .help("Order by \(title.lowercased())")
    }

    @ViewBuilder
    private func listRow(_ entry: LibraryEntry) -> some View {
        let isFolder = entry.item.isFolder
        Button {
            if selection.isActive {
                selection.toggle(entry.id)
            } else if isFolder {
                open(entry)
            } else {
                play(entry)
            }
        } label: {
            HStack(spacing: Theme.Space.sm) {
                if selection.isActive {
                    Image(systemName: selection.contains(entry.id)
                          ? "checkmark.circle.fill" : "circle")
                        .font(Theme.Glyph.md())
                        .foregroundStyle(selection.contains(entry.id)
                                         ? Theme.Palette.accent : Theme.Palette.textMuted)
                }

                listStill(entry)

                Text(shownName(entry))
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .lineLimit(1)
                    .truncationMode(.middle)

                Spacer(minLength: Theme.Space.md)

                // The one thing a tile cannot show and a row can: whether it has
                // been watched, stated rather than drawn as a dot in a corner.
                if !isFolder, entry.isPlayed {
                    Image(systemName: "checkmark.circle.fill")
                        .font(Theme.Glyph.sm())
                        .foregroundStyle(Theme.Palette.accent)
                }
                IncompleteMark(item: entry.item, style: .inRow)
                if let held = contents[entry.id] { listFact(held.videos == 1 ? "1 video" : "\(held.videos.formatted()) videos") }
                listFact(FolderContents.length(contents[entry.id]?.seconds ?? entry.item.runtimeSeconds ?? 0) ?? "")
                    .frame(width: Self.lengthWidth, alignment: .trailing)
                listFact(FolderArrangement.added(entry, contents[entry.id])?.formatted(date: .abbreviated, time: .omitted) ?? "")
                    .frame(width: Self.addedWidth, alignment: .trailing)
            }
            .padding(.leading, Theme.Space.lg)
            .padding(.trailing, Theme.Space.xxl)
            .padding(.vertical, Theme.Space.xs)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .modifier(MetadataContextMenu(actions: actions(for: entry)))
    }

    private func listFact(_ words: String) -> some View {
        Text(words)
            .font(Theme.Font.caption)
            .foregroundStyle(Theme.Palette.textMuted)
            .monospacedDigit()
            .lineLimit(1)
    }

    /// The video's own still; a folder's first, with the folder's mark on it.
    private func listStill(_ entry: LibraryEntry) -> some View {
        SmallStill(entry: entry, held: contents[entry.id], width: Self.stillWidth, serverURL: serverURL, pipeline: pipeline)
    }
}

/// A video's still in a row, or a folder's first one with the folder's mark on it.
struct SmallStill: View {
    let entry: LibraryEntry
    let held: FolderContents?
    let width: CGFloat
    let serverURL: URL
    let pipeline: ImagePipeline
    @State private var isHovering = false
    @Environment(\.displayScale) private var scale

    var body: some View {
        let request = (entry.item.isFolder ? held?.prints.first : entry).flatMap { FolderPrint.request($0, serverURL, width, scale) }
        ZStack {
            if let request {
                RemoteImage(request: request, pipeline: pipeline).coverHeldBack(libraryId: entry.item.libraryId, isHovering: isHovering)
            } else {
                Theme.Palette.surface
            }
        }
        .frame(width: width, height: width / Theme.Art.thumbAspect)
        .overlay(alignment: request == nil ? .center : .bottomLeading) {
            if entry.item.isFolder || request == nil {
                Image(systemName: entry.item.isFolder ? "folder.fill" : "film")
                    .font(Theme.Glyph.sm())
                    .foregroundStyle(request == nil ? Theme.Palette.textMuted : Theme.Palette.onArtworkText)
                    .padding(Theme.Space.xs)
                    .background { if request != nil { RoundedRectangle(cornerRadius: Theme.Radius.badge).fill(Theme.Palette.onArtworkStrong) } }
            }
        }
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.badge, style: .continuous))
        .onHover { isHovering = $0 }
    }
}
