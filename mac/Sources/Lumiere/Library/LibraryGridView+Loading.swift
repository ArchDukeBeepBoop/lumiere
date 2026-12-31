import SwiftUI
import LumiereKit

/// How the grid fills itself: one row, one page, or the whole thing again.
///
/// Split from LibraryGridView.swift for the project's 300-line rule.
extension LibraryGridView {

    /// Re-reads one row and swaps it in place.
    ///
    /// What an edit needs, and what `reload()` cannot give it: reload empties
    /// `entries` and refetches from offset zero, so the grid loses every page it
    /// had loaded and the scroll position with them. Editing the title of
    /// something eight screens down threw you back to the top — the change landed
    /// and you could no longer see it.
    ///
    /// Only the row changed, so nothing else moves and nothing is refetched.
    func refreshRow(id: String) async {
        guard entries.contains(where: { $0.id == id }),
              let fresh = (try? await repository.entriesById([id]))?.first else { return }
        InPlace.swap(fresh, in: &entries)
    }

    var placeKey: String { "grid:\(libraryId):\(tab):\(filter.isEmpty ? "" : "filtered")" }
    private var roomKey: String { PagePlace.key(placeKey, inRoom: app?.isShowingPrivateLibraries == true) }
    var placeOrder: String { "\(tab)\(sort)\(String(describing: descending))\(filter)" }

    /// A new order or filter is a new list, read from its top. The first change
    /// is only the saved sort arriving, before anything has loaded.
    func startOver() {
        if generation > 0 { PagePlace.memory.forget(roomKey) }
        Task { await reload() }
    }

    private func noteCount() {
        if activeFilter == nil { PagePlace.memory.remember(count: entries.count, for: roomKey) }
    }

    /// Reads the list again, as much of it as was loaded: back to one page, and
    /// a reader ten pages down was at the top after every trip to a title.
    func reload() async {
        isLoading = true
        // Bumped before anything is awaited. A page already in flight — a scroll
        // that fired just as the filter debounce landed — used to finish and append
        // its pre-filter rows to the array reload had just cleared, so the grid
        // showed unfiltered results under a filter, or an empty-library message.
        generation += 1
        let pass = generation
        // The old rows stay on screen until the new first page is in, and the
        // count, the rail and that page are read together. Emptying first, then
        // reading one after another, was the blank flash and the lag on every
        // change of sort — the release-date sort in the private room most of all.
        async let counted = repository.count(
            types: wallTypes,
            libraryId: libraryId, searchTerm: activeFilter,
            filter: filter
        )
        // The rail describes the whole library, so it is rebuilt whenever what
        // "first" means changes — a genre filter or a different sort.
        async let railed = repository.alphabetAnchors(
            libraryId: libraryId,
            types: wallTypes,
            sort: sort,
            // What the grid is filtered by, so the rail counts the rows that
            // are actually on screen rather than the whole library.
            searchTerm: activeFilter,
            filter: filter
        )
        let kept = activeFilter == nil ? PagePlace.memory.count(roomKey) : 0
        async let first = fetchPage(offset: 0, limit: max(pageSize, kept))
        let (newTotal, newAnchors, page) = (try? await counted, try? await railed, await first)
        guard pass == generation else { return }
        defer { isLoading = false }
        // No answer keeps what is on screen: a failed read is not an empty library.
        guard let page else { return }
        total = newTotal ?? total
        anchors = newAnchors ?? []
        if entries != page { entries = page }
        offset = page.count
        noteCount()
    }

    func loadPage(generation: Int? = nil) async {
        let generation = generation ?? self.generation
        // The guard admits a *newer* generation, and that is the whole fix.
        //
        // It used to be a plain `!isLoadingPage`, which meant a fresh load whose
        // page fetch arrived while a scroll-triggered page was still in flight
        // returned immediately, having already cleared `entries` — and the in-flight
        // page then discarded itself as stale. The result was a permanently empty
        // list with a non-zero total, no spinner, and nothing left on screen able to
        // trigger paging again.
        //
        // An older page still cannot append, because the generation check after the
        // await rejects it. So letting the newer one through costs one wasted
        // request and fixes the dead end.
        guard !isLoadingPage || generation > loadingGeneration else { return }
        isLoadingPage = true
        loadingGeneration = generation
        defer { isLoadingPage = false }
        let page = await fetchPage(offset: offset) ?? []
        // Discarded if a reload happened while this was in flight: the rows answer
        // a question nobody is asking any more.
        guard generation == self.generation else { return }
        entries.append(contentsOf: page)
        offset += page.count
        noteCount()
    }

    /// In the private room collections have their own shelf and page, so All
    /// is the titles; the Collections tab still shows them here.
    var wallTypes: [JellyfinItem.ItemType] {
        guard tab == .all, app?.isShowingPrivateLibraries == true,
              availableTabs.contains(where: { $0 == .films || $0 == .shows }) else { return tab.types }
        return tab.types.filter { $0 != .boxSet }
    }

    /// One page as the grid is filtered and sorted; nil when the read failed.
    func fetchPage(offset: Int, limit: Int? = nil) async -> [LibraryEntry]? {
        try? await repository.entries(
            types: wallTypes,
            sort: sort,
            descending: descending,
            libraryId: libraryId,
            limit: limit ?? pageSize,
            offset: offset,
            searchTerm: activeFilter,
            filter: filter,
            // The grid keeps every row it pages in, and a full library is tens of
            // thousands of them. See `LibraryRepository.Projection`: 51.7 MB of
            // `ItemRecord` for the Anime library, against 12.3 MB for the columns a
            // tile reads.
            projection: .tile
        )
    }

    /// Right-click actions, nil without an AppModel so a card simply has no menu
    /// rather than a menu that cannot act.
    func loadMoreIfNeeded(currentItem entry: LibraryEntry) async {
        // Not while a reload is reading: the rows on screen are the old order's,
        // and a page appended to them now would be the old order's next page.
        guard !isLoading, entries.count < total,
              let index = entries.firstIndex(where: { $0.id == entry.id }),
              index >= entries.count - 12 else { return }
        await loadPage()
    }

    /// What the bar offers, asked the way the grid is filtered so a pill never
    /// offers a choice with nothing behind it. A failed read keeps what is there.
    func loadFilterChoices() async {
        if let fresh = try? await repository.filterChoices(
            libraryId: libraryId, types: wallTypes) { choices = fresh }
        if let known = try? await repository.hasStandings() { knowsStandings = known }
        // One named so, or one looked up on AniList (Settings › Anime Franchises).
        let name = ((try? await repository.libraries()) ?? []).first { $0.id == libraryId }?.name ?? ""
        isAnime = LibraryKinds.isAnime(name)
        if !isAnime, let client = app?.client {
            isAnime = (try? await client.aniListStatus())?.libraries?.contains { $0.id == libraryId && $0.on } ?? false
        }
    }
}
