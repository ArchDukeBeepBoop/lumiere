import SwiftUI
import LumiereKit

/// The wall itself: what a folder's contents look like laid out.
///
/// Split from FolderBrowserView.swift for the project's 300-line limit. Not private,
/// for the usual reason — Swift scopes `private` to the file and the body that draws
/// this lives next door.
extension FolderBrowserView {

    /// Which layout is showing. The three cases differ only below the empty and
    /// loading states, which every layout shares.
    @ViewBuilder
    var content: some View {
        switch viewMode {
        case .icon:   emptyOr(iconContent)
        case .list:   emptyOr(listContent)
        // Results come from many folders, which columns cannot show as one pane.
        case .column: if deepResults == nil { columnContent } else { emptyOr(listContent) }
        }
    }

    /// The states that come before a layout: still reading, or nothing to lay out.
    ///
    /// Columns are exempt — a column view draws its own per-pane spinner, and a
    /// full-screen one over it would hide the panes that are already filled.
    @ViewBuilder
    func emptyOr<Layout: View>(_ layout: Layout) -> some View {
        if isLoading {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if entries.isEmpty {
            emptyState
        } else {
            layout
        }
    }

    var emptyState: some View {
        EmptyStateView(reason: .empty(
            icon: neverSynced ? "arrow.triangle.2.circlepath" : "folder",
            title: neverSynced ? "Not synced yet" : "Empty folder",
            detail: neverSynced
                ? "This library's contents have not finished syncing. Folders appear "
                + "as they arrive."
                : "This folder has no videos in it, or "
                + "what is here is not a format Lumiere plays."
        ))
    }

    var iconContent: some View {
        // Outside the scroll view: the rows are worked out for the width there is.
        GeometryReader { geometry in
            let sections = sections.map { section in
                (title: section.title, rows: rows(section.folders, in: geometry) + rows(section.files, in: geometry))
            }
            ScrollViewReader { proxy in
                bringingIntoView(proxy, row: rowId(of: pointedOut, in: sections.flatMap(\.rows)), keepingPlace(ScrollView {
                    LazyVStack(alignment: .leading, spacing: Theme.Space.xl) {
                        heading
                        ForEach(sections, id: \.title) { section in
                            if let title = section.title {
                                Text(title).font(Theme.Font.sectionHeader).foregroundStyle(Theme.Palette.textSecondary)
                            }
                            ForEach(section.rows) { row in
                                HStack(alignment: .top, spacing: Theme.Space.lg) {
                                    ForEach(row.entries) { entry in
                                        cell(entry, height: row.height).overlay { pointer(to: entry) }
                                    }
                                }
                            }
                        }
                    }
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(Theme.Space.lg)
                }))
                // Over the page, not beside it, so that the rows keep their width when it appears.
                .overlay(alignment: .trailing) { rail(proxy, rows: sections.flatMap(\.rows)) }
            }
        }
    }

    private var sections: [FolderArrangement.Section] {
        let arranged = arranged, today = Calendar.current.startOfDay(for: Date())
        return kept.sections.value(for: .init(entries: arranged, contents: contents, arrangement: arrangement, day: today)) {
            arrangement.sections(arranged, contents: contents)
        }
    }

    /// Of a folder's large still, in proportion to the slider.
    var folderHeight: CGFloat {
        TileScale.fileWidth(tile: tileWidth, defaultTile: Double(Theme.Art.posterWidth), card: Theme.Art.folderStill)
    }

    /// One row is one thing to the lazy stack: a long folder only draws what is near the window, and a letter can be
    /// jumped to by the row it is in.
    struct TileRow: Identifiable {
        let entries: [LibraryEntry]
        let height: CGFloat
        var id: String { "row " + (entries.first?.id ?? "") }
    }

    private func rowId(of entry: String?, in rows: [TileRow]) -> String? {
        entry.flatMap { id in rows.first { $0.entries.contains { $0.id == id } }?.id }
    }

    /// All folders, or all files.
    private func rows(_ entries: [LibraryEntry], in geometry: GeometryProxy) -> [TileRow] {
        let tiles: [WallRows.Tile], height: CGFloat
        if entries.first?.item.isFolder != true {
            (tiles, height) = (entries.map { _ in .init(aspect: Theme.Art.thumbAspect) }, fileWidth / Theme.Art.thumbAspect)
        } else if cover == .prints {
            (tiles, height) = (entries.map { FolderPlate.tile(contents[$0.id] ?? .init()) }, folderHeight)
        } else {
            (tiles, height) = (entries.map { _ in .init(aspect: tileAspect) }, cellWidth / tileAspect)
        }
        return WallRows.rows(tiles, height: height, gap: Theme.Space.lg, available: available(in: geometry),
                             most: entries.first?.item.isFolder == true ? 1.2 : WallRows.most)
            .map { TileRow(entries: Array(entries[$0.tiles]), height: $0.height) }
    }

    /// Letters mean nothing in an order that is not by name. `rows`: nil where every entry is a row of its own.
    @ViewBuilder
    func rail(_ proxy: ScrollViewProxy, rows: [TileRow]? = nil) -> some View {
        if arrangement == .name, visibleEntries.count > 12 {
            let row = Dictionary(rows?.flatMap { row in row.entries.map { ($0.id, row.id) } } ?? [], uniquingKeysWith: { first, _ in first })
            AlphabetRail(destinations: railDestinations.mapValues { row[$0] ?? $0 }, proxy: proxy)
        }
    }

    /// The open folder's name and what is in it. The library's own name is in the bar.
    @ViewBuilder
    var heading: some View {
        if let folder = path.last, shelfFilter.isEmpty {
            let here = here
            FolderHeading(name: folder.name, summary: here.summary, shared: shared.words,
                          previous: sibling(-1), next: sibling(1),
                          onOpen: { path[path.count - 1] = (id: $0.id, name: $0.item.name) },
                          onPlayAny: here.videos < 2 ? nil : { Task { await playAny() } },
                          still: (contents[folder.id] ?? here).prints.first.flatMap { FolderPrint.request($0, serverURL, Self.stillWidth, scale) },
                          pipeline: pipeline)
        }
    }

    /// The room a row of tiles actually has: the window, less the wall's own padding
    /// on both sides. The A–Z rail is not subtracted — it is an overlay, drawn over
    /// the last column's own margin rather than taking width from the grid.
    func available(in geometry: GeometryProxy) -> CGFloat {
        geometry.size.width - Theme.Space.lg * 2
    }

}
