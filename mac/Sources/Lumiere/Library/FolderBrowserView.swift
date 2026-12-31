import SwiftUI
import LumiereKit

/// Browses a library the way it sits on disk.
///
/// For libraries holding loose files rather than matched titles — "3D", "My Videos" —
/// where the metadata grid is the wrong shape: it drops the folders the user organised
/// things into and flattens hundreds of files into one alphabetical wall.
///
/// Its own view rather than a mode flag on `LibraryGridView`, because the two differ
/// in what they *are*: this one has navigation state and a path, and shows every item
/// including the folders and untyped videos the grid deliberately filters out.
struct FolderBrowserView: View {
    let libraryId: String
    let title: String
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    /// Plays an item, optionally one particular file of it.
    ///
    /// The source id matters for the files Jellyfin merged into a neighbour: they
    /// have no item of their own, so playing one means naming the item that swallowed
    /// it *and* which of its files to open. See `ItemVersionRecord`.
    let onPlay: (String, String?) -> Void
    /// Optional so a preview can build one without a session. Present so a video
    /// file can be given a thumbnail generated from its own frames, which needs a
    /// client — and the folder browser is exactly where files with no artwork end up.
    var app: AppModel?

    /// Where we are. The library itself is the root, and each entry is one level down.
    @State var path: [(id: String, name: String)] = []
    @State var entries: [LibraryEntry] = []
    @State var isLoading = true
    /// Distinguishes an empty folder from one whose contents are not cached yet — they
    /// look the same and need different explanations.
    @State var neverSynced = false
    /// Per-folder, and reset on navigation: a filter that survived stepping into a
    /// subfolder would hide most of what you just opened.
    @State var shelfFilter = ""
    /// Files found under this folder at any depth while searching. See +Search.
    @State var deepResults: [LibraryEntry]?
    @State var selection = BatchSelection()
    @State var moving: [LibraryEntry] = []  // The Move sheet's items. See +Move.
    @State var loadedId: String?  // The folder `entries` is of. See +Place.
    /// One folder's listing per parent id, for the column layout. Kept across
    /// navigation on purpose: walking back up a path you already opened should not
    /// re-read every level above you.
    @State var columnCache: [String: [LibraryEntry]] = [:]

    @Environment(\.displayScale) var scale
    /// Same key as LibraryGridView's tile-size control — one preference for every
    /// grid, not a per-library setting.
    @AppStorage("gridTileWidth") var tileWidth: Double = Double(Theme.Art.posterWidth)
    /// Where the slider's value lives while the thumb is down. See
    /// `tileSizeControl`.
    @State var draftTileWidth: Double = Double(Theme.Art.posterWidth)
    /// The shared menu's state. See `EntryActionState`.
    @State var entryState = EntryActionState()
    /// What each folder on screen holds. See `FolderContents`.
    @State var kept = FolderPageKept()
    @State var contents: [String: FolderContents] = [:]
    /// The folders beside the open one, for stepping to the next.
    @State var siblings: [LibraryEntry] = []
    /// What the open folder's file names have in common. See `SharedName`.
    @State var shared = SharedName.none
    @State var peek = FolderPeek()
    /// What a jump led to, and which jump. See `FolderJumping`.
    @State var pointedOut: String?
    @State var followed: UUID?
    /// How folders are drawn and in what order, each library its own.
    @AppStorage(FolderCover.storageKey) var coverRaw = ""
    @AppStorage(FolderArrangement.storageKey) var arrangementRaw = ""
    /// Icons, list or columns, remembered per library. See `FolderViewMode`.
    @AppStorage(FolderViewMode.storageKey) var viewModeRaw = ""

    // Not private: the layouts in the +List and +Columns files read it.
    var viewMode: FolderViewMode {
        FolderViewMode.mode(for: libraryId, in: viewModeRaw)
    }

    var cover: FolderCover { PerLibrary.value(for: libraryId, in: coverRaw) ?? .prints }
    var arrangement: FolderArrangement { PerLibrary.value(for: libraryId, in: arrangementRaw) ?? .name }

    /// A plain folder's own size. The other kind takes its width from what it holds.
    var tileAspect: CGFloat { cover == .wide ? Theme.Art.thumbAspect : 1 }
    var cellWidth: CGFloat { CGFloat(tileWidth) * (cover == .wide ? 1.6 : 1) }

    /// How wide a video file is drawn: exactly a Continue Watching card.
    ///
    /// Asked for directly, and it is the right size for what these tiles are. A
    /// loose file in one of these libraries has no scraped poster — its picture is
    /// a frame grab off the video, which is 16:9 — so it is the same kind of tile
    /// as the one on the home row, and two sizes for one kind of thing is the
    /// mismatch that was visible between the two screens.
    ///
    /// Driven by the tile slider, in proportion, since 2026-12-07: fixed, the
    /// slider did nothing in a folder of videos. At the slider's default it is
    /// still the home card's width. See `TileScale`.
    var fileWidth: CGFloat {
        TileScale.fileWidth(tile: tileWidth, defaultTile: Double(Theme.Art.posterWidth),
                            card: Theme.Art.continueCardWidth)
    }

    /// In the chosen order, folders before files, by the names printed on them.
    var arranged: [LibraryEntry] {
        let shown = visibleEntries
        return kept.order.value(for: .init(entries: shown, contents: contents, arrangement: arrangement)) {
            arrangement.sorted(shown, contents: contents, name: { displayName($0) })
        }
    }

    var currentId: String { path.last?.id ?? libraryId }

    // Not private, here and below: FolderBrowserView+Wall.swift draws with these
    // and Swift scopes `private` to the file.
    var visibleEntries: [LibraryEntry] {
        let needle = shelfFilter.trimmingCharacters(in: .whitespaces).lowercased()
        guard !needle.isEmpty else { return entries }
        // Both the drawn title and the item's name. A file is labelled with its
        // filename here, so that has to match; the metadata name is kept as a
        // second key because it is sometimes the tidier of the two and someone
        // typing it should not come up empty.
        return kept.found.value(for: .init(entries: entries, deep: deepResults, needle: needle)) {
            withDeepResults(entries.filter {
                displayName($0).lowercased().contains(needle) || $0.item.name.lowercased().contains(needle)
            })
        }
    }

    /// Folders and files share one rail. They are sorted folders-first, so the
    /// letters point at whichever comes first under each — which is what someone
    /// jumping to "S" in a folder of both actually wants.
    var railDestinations: [String: String] {
        let arranged = arranged
        return kept.rail.value(for: .init(entries: arranged, shared: shared, isSearch: deepResults != nil)) {
            AlphabetIndex.firstIds(in: arranged, id: { $0.id }, sortKey: { shownName($0) }, name: { shownName($0) })
        }
    }

    var body: some View {
        VStack(spacing: 0) {
            breadcrumb
            Divider()
            withMoveSheet(content)
        }
        .background { PageGround() }
        // The shared sheets. Most stay shut here — see `allowsMetadata` in
        // `actions(for:)` — but Add to Playlist is offered and needs a host, or
        // it is a menu item that opens nothing.
        .entryActions(entryState, in: entryContext)
        .safeAreaInset(edge: .bottom) {
            if selection.isActive {
                BatchActionBar(
                    selection: selection,
                    totalVisible: visibleEntries.count,
                    onSelectAll: { selection.selectAll(visibleEntries.map(\.id)) },
                    onFavourite: nil,
                    onMarkWatched: { await batchWatched($0) },
                    onAddToCollection: nil,
                    onAddToPlaylist: nil,
                    onMove: app?.client == nil ? nil : { beginBatchMove() }, quickMove: quickMove(chosen),
                    onShowInFinder: app?.showInFinder(chosen.map(\.item))
                )
                .transition(.move(edge: .bottom))
            }
        }
        .animation(Theme.Motion.transition, value: selection.isActive)
        .task(id: currentId) { await load() }
        .onChange(of: currentId) {
            peek.entry = nil
            if currentId != app?.folderJump?.folderId { pointedOut = nil }
        }
        .stepsBack(while: !path.isEmpty) { path = path.dropLast() }
        .onChange(of: path.map(\.id), initial: true) { old, new in pathChanged(initial: old == new && new.isEmpty) }
        // After the line above, which puts back the folder this library was left in.
        .onChange(of: app?.folderJump, initial: true) { followJump() }
        .task(id: shelfFilter + "\u{1}" + currentId) { await searchBelow() }
        // A whole reload, unlike the paged grids: this is one folder's listing,
        // it does not page, and the tick on a file is the thing most likely to
        // have changed while the player was over this view.
        // Every change, a sync of this library included: it is the only way new
        // files appear.
        .onLibraryChange { _ in
            await load()
            await refreshColumns()
        }
    }

    // MARK: - Path

    private var breadcrumb: some View {
        HStack(spacing: Theme.Space.xs) {
            // Always a way back to the root, however deep you went.
            Button(title) { path = [] }
                .buttonStyle(.plain)
                .foregroundStyle(path.isEmpty ? Theme.Palette.textPrimary : Theme.Palette.accent)

            ForEach(Array(path.enumerated()), id: \.offset) { index, level in
                Image(systemName: "chevron.right")
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.textMuted)
                Button(level.name) {
                    // Truncating rather than popping one level, so clicking a mid-path
                    // crumb goes there directly.
                    path = Array(path.prefix(index + 1))
                }
                .buttonStyle(.plain)
                .foregroundStyle(
                    index == path.count - 1 ? Theme.Palette.textPrimary : Theme.Palette.accent
                )
            }
            Spacer()
            ShelfSearchField(
                text: $shelfFilter,
                placeholder: path.isEmpty ? "Search library" : "Search this folder",
                matchCount: visibleEntries.count
            )
            Button { selection.isActive ? selection.end() : selection.begin() } label: {
                Image(systemName: selection.isActive
                      ? "checkmark.circle.fill" : "checkmark.circle")
                    .font(Theme.Glyph.md())
            }
            .buttonStyle(.plain)
            .foregroundStyle(selection.isActive
                             ? Theme.Palette.accent : Theme.Palette.textSecondary)
            .labelledHelp("Select several files and act on all of them")

            viewModeControl
            arrangementControl
            // A list and a column have no tiles.
            if viewMode == .icon {
                coverControl
                tileSizeControl
            }
            if let countText { Text(countText).font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted) }
        }
        .font(Theme.Font.body)
        .lineLimit(1)
        .padding(.horizontal, Theme.Space.lg)
        .padding(.vertical, Theme.Space.md)
    }

    private func batchWatched(_ played: Bool) async {
        await selection.run { await repository.setPlayed(itemId: $0, played: played) }
        selection.end()
        await load()
    }
}
