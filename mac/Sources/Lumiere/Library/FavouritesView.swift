import SwiftUI
import LumiereKit

/// Everything starred, across every library.
///
/// Read from the cache, so it works offline. Opens on shelves worth coming
/// back to (`FavouritesShelvesView`); the wall below is titles only.
struct FavouritesView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    var app: AppModel?

    /// The collection a deletion has been asked for, held while it is confirmed.
    @State private var deleteCollectionTarget: LibraryEntry?
    /// The shared right-click menu. See `EntryActionState`.
    @State private var entryActions = EntryActionState()
    @State private var shelfFilter = ""
    @State private var selection = BatchSelection()
    @State private var batchPlaylistIds: [String] = []
    @State private var entries: [LibraryEntry] = []
    /// The sidebar's library order, so the sections below agree with it.
    @State private var libraryOrder: [(id: String, name: String)] = []
    @State private var total = 0
    @State private var isLoadingPage = false
    private let pageSize = 120
    @State private var isLoading = true
    @State private var shelves = FavouriteShelves()
    /// The wall's order, per room. Titles only: episodes have their shelf.
    @AppStorage("favouritesSort") private var sort: LibraryRepository.Sort = .title
    static let wallTypes = ["Series", "Movie", "BoxSet", "Folder"]

    /// The same posters, at the same size and spacing, as every other wall.
    private let columns = [
        GridItem(.adaptive(minimum: Theme.Art.shelfPosterWidth), spacing: Theme.Space.tileGap, alignment: .top)
    ]

    var body: some View {
        Group {
            if isLoading {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            } else if entries.isEmpty && shelves.keepGoing.isEmpty && shelves.moments.isEmpty {
                empty
            } else {
                grid
            }
        }
        // No canvas fill: the root supplies the background.
        .task { await load() }
        // Starring something elsewhere puts it on this page, so an id we do not
        // already hold means reload. One we do hold is refreshed where it sits,
        // which keeps the reader's place in a grid that pages.
        .onLibraryChange { change in
            if let id = change.itemId, entries.contains(where: { $0.id == id }) {
                await refreshRow(id: id)
            } else {
                await load()
            }
        }
    }

    private var visibleEntries: [LibraryEntry] {
        let needle = shelfFilter.trimmingCharacters(in: .whitespaces).lowercased()
        guard !needle.isEmpty else { return entries }
        return entries.filter {
            $0.item.name.lowercased().contains(needle)
                || ($0.item.seriesName?.lowercased().contains(needle) ?? false)
        }
    }

    private var grid: some View {
        VStack(spacing: 0) {
            HStack {
                ShelfSearchField(
                    text: $shelfFilter,
                    placeholder: "Filter favourites",
                    matchCount: visibleEntries.count,
                    // Says how far in you are while there is more behind it.
                    totalCount: shelfFilter.isEmpty && entries.count < total ? total : nil
                )
                Spacer()
                Picker("Sort", selection: $sort) {
                    Text("A–Z").tag(LibraryRepository.Sort.title)
                    Text("Recently Added").tag(LibraryRepository.Sort.dateAdded)
                    Text("Newest").tag(LibraryRepository.Sort.releaseDate)
                    Text("Highest Rated").tag(LibraryRepository.Sort.rating)
                }
                .labelsHidden().frame(width: 150)
                .onChange(of: sort) { Task { await load() } }
                Button { selection.isActive ? selection.end() : selection.begin() } label: {
                    Image(systemName: selection.isActive
                          ? "checkmark.circle.fill" : "checkmark.circle")
                }
                .buttonStyle(.plain)
                .foregroundStyle(selection.isActive
                                 ? Theme.Palette.accent : Theme.Palette.textSecondary)
                .labelledHelp("Select several and act on all of them")
            }
            .padding(.horizontal, Theme.Space.shelfInset)
            .padding(.top, Theme.Space.md)

            ScrollViewReader { proxy in
                gridBody
                    // Overlaid, so the poster wall is the same width with the rail
                    // as without it.
                    .overlay(alignment: .trailing) {
                        if visibleEntries.count > 30, sort == .title {
                            AlphabetRail(
                                destinations: AlphabetIndex.firstIds(
                                    in: visibleEntries,
                                    id: { $0.id },
                                    sortKey: { $0.item.sortName },
                                    name: { $0.item.name }
                                ),
                                proxy: proxy
                            )
                        }
                    }
            }
        }
        .safeAreaInset(edge: .bottom) {
            if selection.isActive {
                BatchActionBar(
                    selection: selection,
                    totalVisible: visibleEntries.count,
                    onSelectAll: { selection.selectAll(visibleEntries.map(\.id)) },
                    // Unstar, not star: everything here is already a favourite, so
                    // the only useful bulk action on this shelf is removal.
                    onFavourite: { await batchUnfavourite() },
                    onMarkWatched: { await batchWatched($0) },
                    onAddToCollection: nil,
                    onAddToPlaylist: { batchPlaylistIds = Array(selection.ids) }
                )
                .transition(.move(edge: .bottom))
            }
        }
        .animation(Theme.Motion.transition, value: selection.isActive)
        .entryActions(entryActions, in: actionContext)
        .collectionDeleteConfirm(
            target: $deleteCollectionTarget, repository: repository, app: app
        ) {
            await load()
        }
        .sheet(isPresented: Binding(
            get: { !batchPlaylistIds.isEmpty },
            set: { if !$0 { batchPlaylistIds = [] } }
        )) {
            AddToPlaylistSheet(
                itemIds: batchPlaylistIds,
                itemName: "\(batchPlaylistIds.count) titles",
                repository: repository,
                onDone: { batchPlaylistIds = [] }
            )
        }
    }

    private func batchUnfavourite() async {
        await selection.run { id in
            guard let app else { return false }
            return await app.toggleFavourite(itemId: id, isFavourite: true)
        }
        await load()
    }

    private func batchWatched(_ played: Bool) async {
        await selection.run { await repository.setPlayed(itemId: $0, played: played) }
        await load()
    }

    /// One block per library, in the sidebar's order. See `LibraryGrouping`.
    private var sections: [LibraryGrouping.Section] {
        LibraryGrouping.sections(entries: visibleEntries, order: libraryOrder)
    }

    private var gridBody: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Theme.Space.xl) {
                if shelfFilter.isEmpty, !selection.isActive {
                    FavouritesShelvesView(shelves: shelves, serverURL: serverURL, pipeline: pipeline,
                                          app: app, actions: actions(for:))
                }
                FavouritePeopleRow(app: app, serverURL: serverURL, pipeline: pipeline)
                FavouriteStudiosRow(repository: repository)
                ForEach(sections) { section in
                    // Only when there is more than one: a heading over the single
                    // group it describes is a label saying what you can already see.
                    if sections.count > 1 || shelfFilter.isEmpty {
                        ShelfTitleCard(
                            title: sections.count > 1 ? section.name : "Everything Starred",
                            subtitle: sections.count > 1 ? "\(section.entries.count) starred" : "All starred"
                        )
                    }
                    grid(section.entries)
                }
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .keepsPlace("favourites", order: "\(sort)", recording: shelfFilter.isEmpty)
    }

    private func grid(_ rows: [LibraryEntry]) -> some View {
        Group {
            LazyVGrid(columns: columns, spacing: Theme.Space.xl) {
                ForEach(rows) { entry in
                    Group {
                        if selection.isActive {
                            Button { selection.toggle(entry.id) } label: {
                                PosterCard(
                                    entry: entry, serverURL: serverURL, pipeline: pipeline
                                )
                                .overlay {
                                    SelectionOverlay(isSelected: selection.contains(entry.id))
                                }
                            }
                            .buttonStyle(.plain)
                        } else {
                            NavigationLink(value: DetailRoute.forEntry(entry)) {
                                PosterCard(
                                    entry: entry, serverURL: serverURL, pipeline: pipeline,
                                    metadata: actions(for: entry)
                                )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .id(entry.id)
                    .task { await loadMoreIfNeeded(entry) }
                }
            }
            .padding(.horizontal, Theme.Space.shelfInset)
        }
    }

    /// The shared menu, plus the two commands only this shelf can honour. See
    /// `EntryActionState`.
    private func actions(for entry: LibraryEntry) -> MetadataActions? {
        guard var actions = entryActions.actions(for: entry, in: actionContext) else {
            return nil
        }
        actions.beginSelection = { selection.begin(with: entry.id) }
        actions.deleteCollection = entry.item.itemType == .boxSet
            ? { deleteCollectionTarget = entry } : nil
        return actions
    }

    private var actionContext: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: refreshRow)
    }

    /// Re-reads one row in place after a menu command; an unstarred row reloads
    /// the page instead, as it no longer belongs here.
    private func refreshRow(id: String) async {
        guard entries.contains(where: { $0.id == id }),
              let fresh = (try? await repository.entriesById([id]))?.first else { return }
        if fresh.userData?.isFavorite == false {
            await load()
        } else {
            InPlace.swap(fresh, in: &entries)
        }
    }

    /// Pulls the next window in near the end of the grid; not while filtering,
    /// which runs over what is loaded.
    private func loadMoreIfNeeded(_ entry: LibraryEntry) async {
        guard shelfFilter.isEmpty, entries.count < total, !isLoadingPage,
              let index = entries.firstIndex(where: { $0.id == entry.id }),
              index >= entries.count - 24 else { return }

        isLoadingPage = true
        defer { isLoadingPage = false }
        let offset = entries.count, order = sort
        guard let page = try? await repository.favouriteEntries(
            limit: pageSize, offset: offset, types: Self.wallTypes, sort: order
        ), order == sort, entries.count == offset else { return }
        entries.append(contentsOf: page)
        if page.isEmpty { total = entries.count }
    }

    /// The spinner is for the first read only: a reload under a page someone is
    /// reading would throw away their place.
    private func load() async {
        // Once per load, for the section order. Cheap — it is the sidebar's own list.
        if libraryOrder.isEmpty {
            // The home screen's order, not the server's — see `LibraryOrdering`.
            libraryOrder = LibraryOrdering
                .sorted((try? await repository.libraries()) ?? [], id: \.id)
                .map { (id: $0.id, name: $0.name) }
        }
        // Paged with a count: it used to truncate silently at 60, then decoded
        // 2,000 posters at once.
        // A failed read keeps what is shown: no answer is not nothing.
        if let fresh = try? await repository.favouriteCount(types: Self.wallTypes) { total = fresh }
        if let fresh = try? await repository.favouriteEntries(limit: max(pageSize, entries.count), types: Self.wallTypes, sort: sort) {
            entries = fresh
        }
        if let fresh = try? await repository.favouriteShelves(day: DailyOrder.day(Date())) { shelves = fresh }
        isLoading = false
    }
}
