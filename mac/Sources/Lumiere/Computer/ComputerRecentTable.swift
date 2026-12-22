import SwiftUI
import LumiereKit

/// Recent as Finder's list view: one short row per file — name, where it is,
/// size, kind, when it was opened — so a page holds dozens, not twelve
/// (2026-12-21). Click a column to sort by it; click again to reverse.
struct ComputerRecentTable: View {
    let recents: [URL]
    let open: (URL) -> Void

    enum Column: String { case name, folder, size, kind, opened }
    @State private var sort: Column = .opened
    @State private var ascending = false
    @State private var rows: [RecentFile] = []

    static let rowHeight: CGFloat = 24

    var body: some View {
        VStack(spacing: 0) {
            header
            Divider()
            LazyVStack(spacing: 0) {
                ForEach(Array(sorted.enumerated()), id: \.element.url) { index, row in
                    line(row)
                        .background(index.isMultiple(of: 2) ? Color.clear : Theme.Palette.surface.opacity(0.5))
                }
            }
        }
        .background(Theme.Palette.surface.opacity(0.35), in: RoundedRectangle(cornerRadius: Theme.Radius.tile))
        .padding(.horizontal, Theme.Space.shelfInset)
        .task(id: recents) { rows = await RecentFile.read(recents) }
    }

    private var header: some View {
        HStack(spacing: Theme.Space.md) {
            heading("Name", .name).frame(maxWidth: .infinity, alignment: .leading)
            heading("Where", .folder).frame(maxWidth: .infinity, alignment: .leading)
            heading("Size", .size).frame(width: 80, alignment: .trailing)
            heading("Kind", .kind).frame(width: 90, alignment: .leading)
            heading("Opened", .opened).frame(width: 120, alignment: .leading)
        }
        .padding(.horizontal, Theme.Space.md)
        .frame(height: Self.rowHeight)
    }

    private func heading(_ title: String, _ column: Column) -> some View {
        Button {
            if sort == column { ascending.toggle() } else { sort = column; ascending = column != .opened && column != .size }
        } label: {
            HStack(spacing: 3) {
                Text(title)
                if sort == column { Image(systemName: ascending ? "chevron.up" : "chevron.down") }
            }
            .font(Theme.Font.caption.weight(.semibold))
            .foregroundStyle(sort == column ? Theme.Palette.textPrimary : Theme.Palette.textSecondary)
        }
        .buttonStyle(.plain)
    }

    private func line(_ row: RecentFile) -> some View {
        Button { open(row.url) } label: {
            HStack(spacing: Theme.Space.md) {
                HStack(spacing: Theme.Space.sm) {
                    Image(systemName: ComputerRecentList.icon(for: row.url))
                        .foregroundStyle(Theme.Palette.accent)
                        .frame(width: 16)
                    Text(ComputerRecentList.title(for: row.url)).lineLimit(1).truncationMode(.middle)
                }
                .frame(maxWidth: .infinity, alignment: .leading)
                Text(ComputerRecentList.detail(for: row.url)).lineLimit(1).truncationMode(.head)
                    .foregroundStyle(Theme.Palette.textSecondary)
                    .frame(maxWidth: .infinity, alignment: .leading)
                Text(row.size.map { ByteCountFormatter.string(fromByteCount: $0, countStyle: .file) } ?? "—")
                    .monospacedDigit().foregroundStyle(Theme.Palette.textSecondary)
                    .frame(width: 80, alignment: .trailing)
                Text(row.kind).foregroundStyle(Theme.Palette.textSecondary).lineLimit(1)
                    .frame(width: 90, alignment: .leading)
                Text(row.opened.map { $0.formatted(date: .abbreviated, time: .shortened) } ?? "—")
                    .foregroundStyle(Theme.Palette.textSecondary).lineLimit(1)
                    .frame(width: 120, alignment: .leading)
            }
            .font(Theme.Font.captionLarge)
            .foregroundStyle(Theme.Palette.textPrimary)
            .opacity(row.isMissing ? 0.45 : 1)
            .padding(.horizontal, Theme.Space.md)
            .frame(height: Self.rowHeight)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .contextMenu {
            if row.url.isFileURL {
                Button("Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting([row.url]) }
            } else {
                Button("Copy Address") {
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString(row.url.absoluteString, forType: .string)
                }
            }
            Button("Remove from Recent") { OpenRecents.forget(row.url) }
        }
    }

    private var sorted: [RecentFile] {
        let order: (RecentFile, RecentFile) -> Bool
        switch sort {
        case .name: order = { ComputerRecentList.title(for: $0.url).localizedStandardCompare(ComputerRecentList.title(for: $1.url)) == .orderedAscending }
        case .folder: order = { $0.url.deletingLastPathComponent().path.localizedStandardCompare($1.url.deletingLastPathComponent().path) == .orderedAscending }
        case .size: order = { ($0.size ?? -1) < ($1.size ?? -1) }
        case .kind: order = { $0.kind.localizedStandardCompare($1.kind) == .orderedAscending }
        case .opened: order = { $0.rank > $1.rank }
        }
        let up = rows.sorted(by: order)
        return ascending ? up : up.reversed()
    }
}

/// One Recent entry with what the list shows of it, read off the main thread.
struct RecentFile: Sendable {
    let url: URL
    let rank: Int
    let size: Int64?
    let kind: String
    let opened: Date?
    let isMissing: Bool

    static func read(_ urls: [URL]) async -> [RecentFile] {
        let dates = await OpenRecents.dates
        return await Task.detached(priority: .utility) {
            urls.enumerated().map { index, url in
                let values = try? url.resourceValues(forKeys: [.fileSizeKey, .localizedTypeDescriptionKey])
                let missing = url.isFileURL && !FileManager.default.fileExists(atPath: url.path)
                return RecentFile(
                    url: url, rank: urls.count - index,
                    size: values?.fileSize.map(Int64.init),
                    kind: url.isFileURL ? (values?.localizedTypeDescription ?? url.pathExtension.uppercased()) : "Stream",
                    opened: dates[url.absoluteString], isMissing: missing)
            }
        }.value
    }
}
