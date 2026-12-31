import SwiftUI
import LumiereKit

/// Continue Watching or Up Next, drawn for both layouts. See `ProgressLook`.
struct ProgressShelf: View {
    enum Row {
        case resume
        case next(newIds: Set<String>)
    }

    let row: Row
    let title: String
    var subtitle: String?
    var note: String?
    var action: (() -> Void)?
    let entries: [LibraryEntry]
    let serverURL: URL
    let pipeline: ImagePipeline
    let onPlay: (String) -> Void
    let metadata: (LibraryEntry) -> MetadataActions?

    @Environment(AppModel.self) private var app: AppModel?
    @AppStorage(Preference.progressLook.name) private var stored = Preference.progressLook.defaultValue

    private var look: ProgressLook {
        .inUse(stored: stored, inRoom: app?.isShowingPrivateLibraries == true)
    }

    var body: some View {
        switch row {
        case .resume:
            stills(edge: look == .film ? .film : look == .ticket ? .torn : .plain,
                   width: look == .programme ? Theme.Art.bigScreenWidth : Theme.Art.continueCardWidth)
        case .next(let newIds):
            switch look {
            case .film: cards(.poster, Theme.Art.shelfPosterWidth, newIds)
            case .ticket: cards(.ticket, Theme.Art.ticketWidth, newIds)
            case .slate: cards(.slate, Theme.Art.slateWidth, newIds)
            case .programme: programme(newIds)
            case .plain: stills(edge: .plain, width: Theme.Art.continueCardWidth, newIds: newIds)
            }
        }
    }

    private func stills(edge: StillFinish.Edge, width: CGFloat, newIds: Set<String> = []) -> some View {
        Shelf(title: title, subtitle: subtitle, note: note, action: action,
              itemCount: entries.count, itemWidth: width) {
            ForEach(entries) { entry in
                NavigationLink(value: DetailRoute.forEntry(entry)) {
                    WideCard(entry: entry, serverURL: serverURL, pipeline: pipeline, width: width,
                             preferSeriesThumb: true, metadata: metadata(entry),
                             onPlay: { onPlay(entry.id) }, isNew: newIds.contains(entry.id), edge: edge)
                }
                .buttonStyle(.plain)
            }
        }
    }

    private func cards(_ style: UpNextCard.Style, _ width: CGFloat, _ newIds: Set<String>) -> some View {
        Shelf(title: title, subtitle: subtitle, note: note, action: action,
              itemCount: entries.count, itemWidth: width) {
            ForEach(entries) { card($0, style, newIds) }
        }
    }

    /// Three to a column, as a printed programme lists what is on.
    private func programme(_ newIds: Set<String>) -> some View {
        let rows = Theme.Art.programmeRows
        let columns = stride(from: 0, to: entries.count, by: rows).map {
            Array(entries[$0..<min($0 + rows, entries.count)])
        }
        return Shelf(title: title, subtitle: subtitle, note: note, action: action,
                     itemCount: columns.count, itemWidth: Theme.Art.continueCardWidth) {
            ForEach(columns, id: \.first?.id) { column in
                VStack(spacing: Theme.Space.xs) {
                    ForEach(column) { entry in
                        if entry.id != column.first?.id {
                            Rectangle().fill(Theme.Palette.border).frame(height: 1)
                        }
                        card(entry, .row, newIds)
                    }
                }
            }
        }
    }

    private func card(_ entry: LibraryEntry, _ style: UpNextCard.Style, _ newIds: Set<String>) -> some View {
        NavigationLink(value: DetailRoute.forEntry(entry)) {
            UpNextCard(entry: entry, style: style, serverURL: serverURL, pipeline: pipeline,
                       metadata: metadata(entry), isNew: newIds.contains(entry.id), onPlay: { onPlay(entry.id) })
        }
        .buttonStyle(.plain)
    }
}
