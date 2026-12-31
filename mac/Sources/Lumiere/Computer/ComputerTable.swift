import SwiftUI
import LumiereKit

/// The list itself: a real macOS table, so the arrow keys, several rows at
/// once, typing a name and dragging a column all work as in Finder.
struct ComputerTable: View {
    @Bindable var model: ComputerModel
    let open: ([URL]) -> Void
    let play: ([URL]) -> Void
    let forget: ([BrowseItem]) -> Void
    @Binding var showsPreview: Bool

    var body: some View {
        ScrollViewReader { proxy in
            Table(model.shown, selection: $model.selection, sortOrder: $model.sort) {
                TableColumn("Name", value: \.name, comparator: .localizedStandard) { item in
                    ComputerNameCell(item: item, place: model.reached[item.url], showsFolder: model.folder == nil || model.isSearching)
                        .typeSelectEquivalent(Text(item.name))
                }
                TableColumn("Length", value: \.length) { item in
                    quiet(item.length > 0 ? Timecode.string(item.length) : "")
                }
                .width(min: 56, ideal: 70, max: 90)
                TableColumn("Quality", value: \.height) { item in quiet(model.looks[item.url]?.quality ?? "") }
                    .width(min: 60, ideal: 84, max: 110)
                TableColumn("Size", value: \.size) { item in
                    quiet(item.size > 0 ? ByteCountFormatter.string(fromByteCount: item.size, countStyle: .file) : "")
                }
                .width(min: 60, ideal: 76, max: 100)
                TableColumn(model.folder == nil ? "Opened" : "Changed", value: \.date) { item in
                    quiet(item.date == .distantPast ? "" : item.date.formatted(date: .abbreviated, time: .shortened))
                }
                .width(min: 90, ideal: 150, max: 190)
            }
            .scrollContentBackground(.hidden)
            .keepsPlace("computer:\(model.place)", recording: !model.isSearching)
            .contextMenu(forSelectionType: URL.self) { urls in
                menu(model.shown.filter { urls.contains($0.url) })
            } primaryAction: { urls in open(model.shown.map(\.url).filter(urls.contains)) }
            .onKeyPress(.return) {
                guard !model.selection.isEmpty else { return .ignored }
                open(model.picked.map(\.url))
                return .handled
            }
            .onKeyPress(.space) { showsPreview.toggle(); return .handled }
            .onKeyPress(keys: [.upArrow, .downArrow]) { press in
                guard press.modifiers.contains(.command) else { return .ignored }
                if press.key == .upArrow { model.goUp() } else { open(model.picked.map(\.url)) }
                return .handled
            }
            .onChange(of: model.items.map(\.url)) {
                if let picked = model.selection.first { proxy.scrollTo(picked) }
            }
        }
    }

    private func quiet(_ text: String) -> some View {
        Text(text).monospacedDigit().foregroundStyle(Theme.Palette.textSecondary).lineLimit(1)
    }

    @ViewBuilder
    private func menu(_ items: [BrowseItem]) -> some View {
        if !items.isEmpty {
            Button(items.count == 1 && items[0].isFolder ? "Open" : items.count > 1 ? "Play \(items.count) in Order" : "Play") {
                open(items.map(\.url))
            }
            if let folder = items.first, items.count == 1, folder.isFolder {
                Button("Play Everything Inside") { play([folder.url]) }
            }
            if items.contains(where: { model.reached[$0.url]?.isStarted == true }) {
                Button("Forget Where I Left Off") { forget(items) }
            }
            Divider()
            let files = items.map(\.url).filter(\.isFileURL)
            if !files.isEmpty {
                Button("Show in Finder") { NSWorkspace.shared.activateFileViewerSelecting(files) }
            } else {
                Button("Copy Address") {
                    NSPasteboard.general.clearContents()
                    NSPasteboard.general.setString(items.map(\.url.absoluteString).joined(separator: "\n"), forType: .string)
                }
            }
            if model.folder == nil {
                Button("Remove from Recent") { for item in items { OpenRecents.forget(item.url) } }
            }
        }
    }
}

/// A row's name, with how far you are through it.
struct ComputerNameCell: View {
    let item: BrowseItem
    let place: FilePlace?
    let showsFolder: Bool

    var body: some View {
        HStack(spacing: Theme.Space.sm) {
            Image(systemName: icon)
                .foregroundStyle(item.isFolder ? Theme.Palette.accent : Theme.Palette.textSecondary)
                .frame(width: 18)
            Text(item.name).lineLimit(1).truncationMode(.middle)
            if showsFolder, item.url.isFileURL {
                Text(item.url.deletingLastPathComponent().lastPathComponent)
                    .foregroundStyle(Theme.Palette.textMuted).lineLimit(1)
                    .layoutPriority(-1)
            }
            Spacer(minLength: Theme.Space.sm)
            mark
        }
        .opacity(item.isMissing ? 0.45 : 1)
        .help(item.isMissing ? "Not found. Is its drive connected?" : item.name)
    }

    @ViewBuilder
    private var mark: some View {
        if place?.isWatched == true {
            Image(systemName: "checkmark").foregroundStyle(Theme.Palette.textMuted).accessibilityLabel("Watched")
        } else if let place, place.isStarted {
            ProgressView(value: place.fraction ?? 0.05)
                .progressViewStyle(.linear).tint(Theme.Palette.accent).frame(width: 48)
                .accessibilityLabel("Left at \(Timecode.string(place.seconds))")
        }
    }

    private var icon: String { item.isFolder ? "folder.fill" : ComputerNames.icon(for: item.url) }
}

/// How an opened address is drawn and named, here and in File › Open Recent.
enum ComputerNames {
    static func icon(for url: URL) -> String {
        if !url.isFileURL { return "antenna.radiowaves.left.and.right" }
        if url.hasDirectoryPath { return "folder.fill" }
        if StreamPlaylist.isPlaylist(url) { return "list.bullet" }
        return LocalLibrary.audioExtensions.contains(url.pathExtension.lowercased()) ? "music.note" : "film"
    }

    static func title(for url: URL) -> String {
        url.isFileURL ? url.deletingPathExtension().lastPathComponent : (url.host ?? url.absoluteString)
    }
}
