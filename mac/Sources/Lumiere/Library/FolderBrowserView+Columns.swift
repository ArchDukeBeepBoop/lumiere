import SwiftUI
import LumiereKit

/// The column layout: one pane per level, as Finder's column view.
///
/// The reason to have it is depth. These libraries nest — a series folder holding
/// season folders holding files — and both other layouts show exactly one level at
/// a time, so finding your way back up means reading the breadcrumb and clicking
/// it. Columns keep every level you walked through on screen, and moving sideways
/// costs one click instead of a click and a re-read.
///
/// Panes are read from the same cache the wall uses, keyed by parent id, so
/// stepping back into a folder you have already opened costs nothing.
extension FolderBrowserView {

    var columnContent: some View {
        HStack(spacing: 0) {
            panes
            Divider()
            FolderPeekPane(peek: peek, resting: entries.first { $0.id == pointedOut } ?? openFolder, contents: contents, serverURL: serverURL, pipeline: pipeline, name: fileTitle)
        }
    }

    /// Found among the rows of the pane before the last.
    private var openFolder: LibraryEntry? {
        columnParents.dropLast().last.flatMap { columnCache[$0]?.first { $0.id == path.last?.id } }
    }

    private var panes: some View {
        ScrollView(.horizontal) {
            HStack(alignment: .top, spacing: 0) {
                // One pane per level walked, plus the one you are choosing from.
                ForEach(Array(columnParents.enumerated()), id: \.offset) { depth, parent in
                    pane(parentId: parent, depth: depth)
                    Divider()
                }
            }
            .frame(maxHeight: .infinity, alignment: .top)
        }
        .keepsPlace(columnKey(Self.acrossKey), axis: .horizontal, recording: shelfFilter.isEmpty)
        .task(id: columnParents.joined(separator: "/")) { await loadColumns() }
    }

    /// Where each pane was scrolled, and how far across the row of panes was —
    /// in the same memory as the wall's and the list's places.
    static let acrossKey = "\u{2}across"
    func columnKey(_ parentId: String) -> String {
        FolderPlaceMemory.key(library: libraryId, folder: parentId, layout: FolderViewMode.column.rawValue)
    }

    /// The parent id of each pane, left to right: the library, then each folder
    /// stepped into.
    var columnParents: [String] {
        [libraryId] + path.map(\.id)
    }

    @ViewBuilder
    private func pane(parentId: String, depth: Int) -> some View {
        let rows = columnCache[parentId]
        VStack(spacing: 0) {
            if let rows {
                if rows.isEmpty {
                    Text("Empty")
                        .font(Theme.Font.caption)
                        .foregroundStyle(Theme.Palette.textMuted)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                } else {
                    ScrollViewReader { proxy in bringingIntoView(proxy, in: parentId, row: pointedOut, ScrollView {
                        LazyVStack(spacing: 0) {
                            ForEach(arrangement.sorted(rows, contents: contents, name: { displayName($0) })) { entry in
                                columnRow(entry, depth: depth).overlay { if parentId == currentId { pointer(to: entry, inRow: true) } }
                            }
                        }
                        .padding(.vertical, Theme.Space.xs)
                    }
                    .keepsPlace(columnKey(parentId), recording: shelfFilter.isEmpty)) }
                }
            } else {
                ProgressView()
                    .controlSize(.small)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .frame(width: 260)
    }

    @ViewBuilder
    private func columnRow(_ entry: LibraryEntry, depth: Int) -> some View {
        // The row that was chosen at this depth, which is the next pane's parent.
        let isChosen = depth < path.count && path[depth].id == entry.item.id
        Button {
            if entry.item.isFolder {
                // Truncate before appending: clicking in a pane you have already
                // walked past replaces everything to its right, rather than
                // appending a level under a folder you are no longer in.
                path = Array(path.prefix(depth))
                path.append((id: entry.item.id, name: entry.item.name))
            } else {
                play(entry)
            }
        } label: {
            HStack(spacing: Theme.Space.xs) {
                Image(systemName: entry.item.isFolder ? "folder.fill" : "film")
                    .font(Theme.Glyph.sm())
                    .foregroundStyle(isChosen
                                     ? Theme.Palette.textPrimary
                                     : (entry.item.isFolder
                                        ? Theme.Palette.accent : Theme.Palette.textMuted))
                    .frame(width: 16)

                Text(displayName(entry))
                    .font(Theme.Font.caption)
                    .foregroundStyle(isChosen
                                     ? Theme.Palette.textPrimary : Theme.Palette.textSecondary)
                    .lineLimit(1)
                    .truncationMode(.middle)

                Spacer(minLength: 0)
                IncompleteMark(item: entry.item, style: .inRow)

                // The chevron a column view is read by: it says this row goes
                // somewhere, before you click it.
                if entry.item.isFolder {
                    Image(systemName: "chevron.right")
                        .font(Theme.Glyph.xs(.semibold))
                        .foregroundStyle(Theme.Palette.textMuted)
                }
            }
            .padding(.horizontal, Theme.Space.sm)
            .padding(.vertical, 5)
            .background(
                isChosen ? Theme.Palette.surfaceRaised : .clear,
                in: RoundedRectangle(cornerRadius: Theme.Radius.badge)
            )
            .padding(.horizontal, Theme.Space.xs)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .onHover { if $0 { peek.entry = entry } }
        .modifier(MetadataContextMenu(actions: actions(for: entry)))
    }

    /// Fills any pane that has not been read yet.
    ///
    /// Only the missing ones: walking back up a path must not re-fetch every level
    /// above it, and the cache is what makes moving between siblings feel like
    /// moving rather than loading.
    func loadColumns() async {
        for parent in columnParents where columnCache[parent] == nil {
            // A read that failed is not an empty folder; the next step into it asks again.
            guard let rows = try? await columnRows(parent) else { continue }
            await readContents(of: rows)
            columnCache[parent] = rows
        }
    }

    func columnRows(_ parent: String) async throws -> [LibraryEntry] {
        try await (parent == libraryId
            ? repository.libraryRootChildren(libraryId: libraryId)
            : repository.folderChildren(parentId: parent))
    }
}
