import SwiftUI
import LumiereKit

/// One home shelf of titles, in the shape it was given. Both layouts draw theirs
/// through here, so a shape means the same row in either.
struct ShapedShelf: View {
    let title: String
    var subtitle: String?
    var note: String?
    var action: (() -> Void)?
    let entries: [LibraryEntry]
    let shape: ShelfShape
    let repository: LibraryRepository
    let serverURL: URL
    let pipeline: ImagePipeline
    let onPlay: (String) -> Void
    let metadata: (LibraryEntry) -> MetadataActions?

    var body: some View {
        switch shape {
        case .poster, .ticket:
            Shelf(title: title, subtitle: subtitle, note: note, action: action,
                  itemCount: entries.count, itemWidth: ShapedShelfCards.width(shape)) {
                ShapedShelfCards(entries: entries, shape: shape, serverURL: serverURL, pipeline: pipeline,
                                 metadata: metadata)
            }
        case .contact:
            ContactShelf(row: self)
        case .frames:
            FrameShelf(row: self)
        }
    }
}

/// Shows as contact sheets. See `ContactCard`.
private struct ContactShelf: View {
    let row: ShapedShelf
    /// Nil until the first read answers.
    @State private var sheets: [String: ContactSheet]?
    @Environment(\.discreetArtLibraryIds) private var discreetArtLibraryIds

    var body: some View {
        Shelf(title: row.title, subtitle: row.subtitle, note: row.note, action: row.action, totalWidth: totalWidth) {
            ForEach(row.entries) { entry in
                NavigationLink(value: DetailRoute.forEntry(entry)) {
                    ContactCard(entry: entry, sheet: sheet(for: entry), serverURL: row.serverURL,
                                pipeline: row.pipeline, onPlay: row.onPlay, metadata: row.metadata)
                }
                .buttonStyle(.plain)
            }
        }
        .task(id: row.entries) { await read() }
        // A finished episode changes its frame, not always the show's own row.
        .onLibraryChange { _ in await read() }
    }

    private var totalWidth: CGFloat {
        row.entries.reduce(0) { $0 + ContactCard.width(sheet(for: $1)) }
            + CGFloat(max(0, row.entries.count - 1)) * Theme.Space.tileGap
    }

    /// None for a library set to show no stills: the cover alone.
    private func sheet(for entry: LibraryEntry) -> ContactSheet? {
        if let library = entry.item.libraryId, discreetArtLibraryIds.contains(library) { return nil }
        return ContactSheet.showId(of: entry).flatMap { sheets?[$0] }
    }

    /// A failed read keeps the frames already shown.
    private func read() async {
        let shows = Set(row.entries.compactMap(ContactSheet.showId))
        guard let fresh = try? await row.repository.contactSheets(showIds: Array(shows)),
              !Task.isCancelled else { return }
        sheets = fresh
    }
}

/// Loose videos in the shape they were shot, two rows deep: twice the titles in
/// the width, and nothing cropped to a poster.
private struct FrameShelf: View {
    let row: ShapedShelf
    @AppStorage("titleStyle") private var titleStyle: TitleStyle = .metadataTitle
    @Environment(\.folderLibraryIds) private var folderLibraryIds

    private var columns: [[LibraryEntry]] {
        stride(from: 0, to: row.entries.count, by: 2).map { Array(row.entries[$0..<min($0 + 2, row.entries.count)]) }
    }

    var body: some View {
        Shelf(title: row.title, subtitle: row.subtitle, note: row.note, action: row.action,
              itemCount: columns.count, itemWidth: Theme.Art.roomFrameWidth) {
            ForEach(columns, id: \.first?.id) { column in
                VStack(alignment: .leading, spacing: Theme.Space.lg) {
                    ForEach(column) { entry in card(entry) }
                }
            }
        }
    }

    private func card(_ entry: LibraryEntry) -> some View {
        NavigationLink(value: DetailRoute.forEntry(entry)) {
            WideCard(
                entry: entry, serverURL: row.serverURL, pipeline: row.pipeline, width: Theme.Art.roomFrameWidth,
                // Two lines cut in the middle: these are filenames.
                titleOverride: FolderTitle.title(for: entry, style: titleStyle, folderLibraryIds: folderLibraryIds),
                metadata: row.metadata(entry),
                onPlay: { row.onPlay(entry.id) }
            )
        }
        .buttonStyle(.plain)
    }
}
