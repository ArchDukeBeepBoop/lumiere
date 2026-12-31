import SwiftUI
import LumiereKit

/// The controls in the breadcrumb: layout, order, folders and size.
///
/// Split from FolderBrowserView.swift for the project's 300-line rule. Not private
/// here for the same reason — the breadcrumb that draws them is in that file, and
/// Swift scopes `private` to the file.
extension FolderBrowserView {

    /// Icons, list or columns — Finder's three, in Finder's order.
    ///
    /// A segmented control rather than a menu: there are three of them, they are
    /// mutually exclusive, and which one is active is worth being able to see
    /// without opening anything.
    var viewModeControl: some View {
        Picker("", selection: Binding(
            get: { viewMode },
            set: { viewModeRaw = FolderViewMode.setting($0, for: libraryId, in: viewModeRaw) }
        )) {
            ForEach(FolderViewMode.allCases) { mode in
                Image(systemName: mode.symbol).tag(mode)
            }
        }
        .labelsHidden()
        .pickerStyle(.segmented)
        .frame(width: 108)
        .labelledHelp("How this library is laid out")
    }

    /// The order, and what folders look like. Both are this library's own.
    var arrangementControl: some View {
        Menu {
            Picker("Order", selection: Binding(
                get: { arrangement },
                set: { arrange(by: $0) }
            )) {
                ForEach(FolderArrangement.allCases) { Text($0.title).tag($0) }
            }
            .pickerStyle(.inline)
        } label: {
            Image(systemName: "arrow.up.arrow.down").font(Theme.Glyph.md())
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize()
        .labelledHelp("Order: \(arrangement.title)")
    }

    func arrange(by new: FolderArrangement) {
        arrangementRaw = PerLibrary.setting(new, for: libraryId, in: arrangementRaw)
    }

    var coverControl: some View {
        Menu {
            Picker("Folders", selection: Binding(
                get: { cover },
                set: { coverRaw = PerLibrary.setting($0, for: libraryId, in: coverRaw) }
            )) {
                ForEach(FolderCover.allCases) { Text($0.title).tag($0) }
            }
            .pickerStyle(.inline)
        } label: {
            Image(systemName: "folder").font(Theme.Glyph.md())
        }
        .menuStyle(.borderlessButton)
        .menuIndicator(.hidden)
        .fixedSize()
        .labelledHelp("How folders are drawn")
    }

    /// While searching, what was found; at the top, everything there is; in a folder its heading says it.
    var countText: String? {
        if shelfFilter.isEmpty, viewMode != .column { return path.isEmpty && !isLoading ? here.summary : nil }
        return visibleEntries.count == 1 ? "1 item" : "\(visibleEntries.count) items"
    }

    /// Same control and range as LibraryGridView's — one shared feel for every grid.
    var tileSizeControl: some View {
        HStack(spacing: Theme.Space.xs) {
            Image(systemName: "square.grid.4x3.fill")
                .font(Theme.Glyph.sm())
                .foregroundStyle(Theme.Palette.textMuted)
            // Committed on release, like the library grid's — and this is the
            // half that "same control and range" missed. The width feeds the
            // image request key, so a continuous binding re-requests and
            // re-decodes every visible tile at each of the sixteen steps on the
            // way from 100 to 260.
            Slider(
                value: $draftTileWidth, in: 100...260, step: 10,
                onEditingChanged: { editing in
                    if !editing { tileWidth = draftTileWidth }
                }
            )
            .frame(width: 90)
            .onAppear { draftTileWidth = tileWidth }
            Image(systemName: "square.grid.2x2.fill")
                .font(Theme.Glyph.md())
                .foregroundStyle(Theme.Palette.textMuted)
        }
        .labelledHelp("Tile size")
    }
}
