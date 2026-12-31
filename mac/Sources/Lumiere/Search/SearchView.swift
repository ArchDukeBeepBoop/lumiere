import SwiftUI
import LumiereKit

/// Search.
///
/// Two passes, and the order matters. The local cache holds every title, so
/// results appear as you type with no round trip. A server query follows a beat
/// later for what the cache cannot answer — cast, overview text — and merges in
/// behind the local ones rather than replacing them, so the list never jumps
/// under the pointer.
struct SearchView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    /// For the actions a result carries. Optional so a preview can leave it out.
    var app: AppModel?

    /// The collection a deletion has been asked for, held while it is confirmed.
    /// Not private: the menu that sets it lives in SearchView+Actions.swift, and
    /// Swift's `private` is file-scoped.
    @State var deleteCollectionTarget: LibraryEntry?
    @State var query = ""
    @State var localResults: [LibraryEntry] = []
    @State var serverResults: [LibraryEntry] = []
    @State private var isSearchingServer = false
    /// The text each half last answered for. See `SearchDisplay`.
    @State private var localAnswered: String?
    @State private var serverAnswered: String?
    @State private var searchTask: Task<Void, Never>?
    /// The shared menu's state. See `EntryActionState`.
    @State var entryState = EntryActionState()
    @State var selection = BatchSelection()
    @State var batchIds: (ids: [String], playlist: Bool) = ([], false)
    /// A saved search being looked at, with its titles. See SearchView+Saved.
    @State var openSaved: SavedSearch?
    @State var savedEntries: [LibraryEntry] = []
    /// nil while reading, true when the read failed — never shown as "no titles".
    @State var savedLoadFailed: Bool?
    /// Bumped when the saved list changes, so the list on the prompt redraws.
    @State var savedVersion = 0
    @FocusState private var isFocused: Bool

    private let columns = [
        GridItem(.adaptive(minimum: 140, maximum: 180), spacing: Theme.Space.lg, alignment: .top)
    ]

    /// Local first, then anything the server found that the cache did not.
    var results: [LibraryEntry] {
        var seen = Set(localResults.map(\.id))
        var combined = localResults
        for entry in serverResults where !seen.contains(entry.id) {
            seen.insert(entry.id)
            combined.append(entry)
        }
        return combined
    }

    var body: some View {
        VStack(spacing: 0) {
            searchField

            if let saved = openSaved, query.isEmpty {
                savedPage(saved)
            } else {
                searchBody
            }
        }
        // Deliberately no canvas fill: the root supplies the background — glass or
        // flat — and repainting it here is what hid it.
        .onAppear { isFocused = true }
        .stepsBack(while: openSaved != nil) { openSaved = nil }
        .onChange(of: query) { if !query.isEmpty { openSaved = nil } }
    }

    @ViewBuilder
    private var searchBody: some View {
            switch SearchDisplay.choose(query: query, localAnswered: localAnswered,
                                        serverAnswered: serverAnswered, resultCount: results.count) {
            case .prompt:
                SavedSearchesList(version: savedVersion, onOpen: open(_:), onDelete: deleteSaved(_:))
                RecentSearchesList { query = $0 }
                prompt
            case .searching:
                emptyState(icon: "magnifyingglass", title: "Searching for \"\(query)\"…",
                           message: "This Mac's library first, then cast and synopsis on the server.")
            case .noResults:
                noResults
            case .results:
                withSearchSelection(resultsGrid(results) { resultsHeader }, all: results.map(\.id))
            }
    }

    private var searchField: some View {
        HStack(spacing: Theme.Space.sm) {
            Image(systemName: "magnifyingglass")
                .foregroundStyle(Theme.Palette.textMuted)
            TextField("Search your library", text: $query)
                .textFieldStyle(.plain)
                .font(Theme.Glyph.lg())
                .foregroundStyle(Theme.Palette.textPrimary)
                .focused($isFocused)
                .onChange(of: query) { search() }

            if isSearchingServer {
                ProgressView().controlSize(.small)
            }
            if !query.isEmpty {
                Button {
                    query = ""
                    localResults = []
                    serverResults = []
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(Theme.Palette.textMuted)
                }
                .buttonStyle(.plain)
                .keyboardShortcut(.escape, modifiers: [])
                .labelledHelp("Clear search")
            }
        }
        .padding(.horizontal, Theme.Space.lg)
        .padding(.vertical, Theme.Space.md)
        .background(Theme.Palette.surface)
        .clipShape(RoundedRectangle(cornerRadius: Theme.Radius.card))
        .padding(Theme.Space.xxl)
    }

    /// The grouped grid, for a live search and for a saved one alike.
    func resultsGrid(_ entries: [LibraryEntry], @ViewBuilder header: () -> some View) -> some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.md) {
                header()

                // Grouped, as Apple TV's search groups them: shows, films,
                // collections, episodes — each a row of large artwork rather
                // than one wall where a film and an episode look alike.
                ForEach(Self.grouped(entries), id: \.title) { group in
                    Shelf(title: group.title, itemCount: group.entries.count,
                          itemWidth: group.wide ? Theme.Art.continueCardWidth * 0.7 : Theme.Art.shelfPosterWidth) {
                        ForEach(group.entries) { entry in searchTile(entry, wide: group.wide) }
                    }
                }
                .padding(.bottom, Theme.Space.xxl)
            }
        }
        .keepsPlace(order: query)
        // Five sheets in one modifier, shared with every other surface that
        // shows tiles. See `EntryActions+Sheets`.
        .entryActions(entryState, in: entryContext)
        .collectionDeleteConfirm(
            target: $deleteCollectionTarget, repository: repository, app: app
        ) {
            search()
        }
    }

    var countLabel: String {
        let total = results.count
        let extra = results.count - localResults.count
        if extra > 0 {
            return "\(total) result\(total == 1 ? "" : "s") · \(extra) from the server"
        }
        return "\(total) result\(total == 1 ? "" : "s")"
    }

    private var prompt: some View {
        emptyState(
            icon: "magnifyingglass",
            title: "Search your library",
            message: "Films, shows and episodes. Titles come from the local cache "
                   + "instantly; cast and synopsis are matched by the server."
        )
    }

    private var noResults: some View {
        emptyState(icon: "questionmark.circle", title: "No matches for \"\(query)\"",
                   message: "Check the spelling, or try part of the title.")
    }

    private func emptyState(icon: String, title: String, message: String) -> some View {
        EmptyStateView(reason: .empty(icon: icon, title: title, detail: message))
    }

    /// Debounced with cancellation: typing "interstellar" runs one server query,
    /// not eleven, and an in-flight one cannot land after a newer keystroke and
    /// overwrite fresher results.
    func search() {
        searchTask?.cancel()
        let term = query.trimmingCharacters(in: .whitespaces)

        guard !term.isEmpty else {
            localResults = []
            serverResults = []
            isSearchingServer = false
            localAnswered = nil
            serverAnswered = nil
            return
        }

        searchTask = Task {
            // The local pass is immediate — it is a SQL LIKE over a cache that is
            // already in memory, and waiting on a debounce for it would make
            // typing feel laggy for no reason.
            let local = (try? await repository.entries(
                // Collections and music included. The menu below has always had a
                // guard for a BoxSet result, which could never fire because the
                // query excluded them — so a collection was unfindable by name, and
                // the only way to a collection page was scrolling the grid it sits in.
                types: [.movie, .series, .episode, .boxSet, .musicAlbum, .audio],
                sort: .title,
                // Fetched wider than shown, then ranked. The old 120 was both
                // the fetch and the answer, so on a large library the exact
                // title could sit outside the window and never be seen.
                limit: 400,
                searchTerm: term
            )) ?? []
            guard !Task.isCancelled else { return }
            localResults = Self.ranked(local, term: term)
            serverResults = []
            localAnswered = term

            try? await Task.sleep(for: .milliseconds(280))
            guard !Task.isCancelled else { return }

            isSearchingServer = true
            defer { isSearchingServer = false }

            // Bounded, like every other server call: an unreachable server must
            // not leave a spinner running behind perfectly good local results.
            let remote = await Timeout.run(seconds: 6) { [repository] in
                (try? await repository.searchServer(term: term)) ?? []
            } ?? []
            guard !Task.isCancelled else { return }
            serverResults = remote
            serverAnswered = term
        }
    }
}

/// The actions a search result carries.
///
/// Split into its own extension because a search hit is the same object as a grid
/// tile and deserves the same menu: finding something and then being unable to
/// favourite it, add it to a playlist, or fix its title is exactly the moment the
/// result stops being useful.
extension SearchView {

    /// Best match first. See `SearchRanking`.
    ///
    /// Sorted here rather than in SQL because relevance is not something the
    /// LIKE that found these rows can express, and 400 rows is nothing to sort.
    static func ranked(_ entries: [LibraryEntry], term: String) -> [LibraryEntry] {
        var scored: [(entry: LibraryEntry, score: Int)] = []
        scored.reserveCapacity(entries.count)
        for entry in entries {
            // A collection is scored by its name without "Collection", so
            // "alien" finds Alien Collection first — then its films below it.
            let isCollection = entry.item.itemType == .boxSet
            let score = SearchRanking.score(
                name: isCollection ? SearchRanking.bareCollectionName(entry.item.name) : entry.item.name,
                term: term,
                kindWeight: isCollection ? 4 : kindWeight(entry.item.itemType)
            )
            scored.append((entry, score))
        }
        scored.sort { left, right in
            if left.score != right.score { return left.score > right.score }
            // Title order within a tie, so a repeated search does not reshuffle
            // results that scored the same.
            let order = left.entry.item.name
                .localizedStandardCompare(right.entry.item.name)
            return order == .orderedAscending
        }
        return scored.prefix(120).map(\.entry)
    }

    /// A series or a film is what someone is usually looking for; an episode or
    /// a track is what they get twelve of. Only ever a tie-break — an episode
    /// searched for by its own exact name still outranks a series that merely
    /// contains the word.
    static func kindWeight(_ type: JellyfinItem.ItemType?) -> Int {
        switch type {
        case .series, .movie, .boxSet: return 3
        case .musicAlbum: return 2
        case .episode: return 1
        default: return 0
        }
    }
}
