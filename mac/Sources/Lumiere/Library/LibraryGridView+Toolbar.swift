import SwiftUI
import LumiereKit

/// The top of a library: its name and size, then the filter bar — search, the
/// order, and a pill for each thing a library can be narrowed by — and under it
/// what is being narrowed now, in words you can take off one at a time.
extension LibraryGridView {

    /// A season picked with its year is what you are looking at, so it heads the page.
    var seasonHeading: String? { filter.heading }

    /// Sorted by release date in an anime library: headed by season. See
    /// `AnimeSeasonSections`. Elsewhere one section with no heading.
    ///
    /// Worked out once per change of rows or order, not on every screen update:
    /// the body asks for it on each redraw, and regrouping every title each time
    /// is what made the release-date sort slow to respond. See `GridLayoutCache`.
    var gridLayout: GridLayoutCache.Layout {
        let entries = visibleEntries
        let seasonal = sort == .releaseDate && isAnime && filter[.season].isEmpty
        return layoutCache.layout(entries: entries, seasonal: seasonal)
    }

    var toolbar: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            HStack(alignment: .firstTextBaseline, spacing: Theme.Space.md) {
                Text(seasonHeading ?? title)
                    .font(Theme.Font.title)
                    .foregroundStyle(Theme.Palette.textPrimary)
                    .lineLimit(1)
                Text(total > 0 ? "\(seasonHeading != nil ? title + " · " : "")\(total.formatted()) title\(total == 1 ? "" : "s")" : " ")
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textMuted)
                    .monospacedDigit()

                Spacer()

                // On the toolbar, not in the Filter menu: a slider inside a
                // macOS menu hardly works, and nobody looks for a zoom there.
                tileSizeControl
                actionsMenu
            }

            filterBar
            LibraryTabBar(available: availableTabs, selection: $tab)
            if !filter.isEmpty {
                FilterChips(filter: $filter, total: total, clear: clearFilters)
            }
        }
        .padding(.horizontal, Theme.Space.xxl)
        .padding(.vertical, Theme.Space.md)
        // Flat, the page's own ground: the glass panel read as a box laid over
        // the library, and the Director did not want it (2026-12-20).
        .background(Theme.Palette.canvas)
        .onChange(of: filter) { Task { await reload() } }
        .onChange(of: SortState(sort: sort, descending: descending)) {
            LibrarySortMemory.write(libraryId, sort: sort, descending: descending)
            Task { await reload() }
        }
    }

    struct SortState: Equatable {
        let sort: LibraryRepository.Sort
        let descending: Bool?
    }

    static let barFields: [TitleFilter.Field] = [.genre, .tag, .studio, .year, .season, .format, .status, .language]

    /// Wraps where the window is narrow. A pill with nothing to choose between
    /// is left out: a film library has no seasons and one format.
    private var filterBar: some View {
        TagFlow(spacing: Theme.Space.sm) {
            FilterSearchPill(text: $shelfFilter, title: title)
                // Re-queries rather than narrowing what is on screen. Debounced,
                // because a keystroke is not a search.
                .onChange(of: shelfFilter) {
                    filterTask?.cancel()
                    filterTask = Task {
                        try? await Task.sleep(for: .milliseconds(250))
                        guard !Task.isCancelled else { return }
                        await reload()
                    }
                }
            SortPill(sort: $sort, descending: $descending, knowsStandings: knowsStandings)
            ForEach(Self.barFields.filter(offers)) { field in
                FilterPill(field: field, choices: choices[field] ?? [], filter: $filter)
            }
            FilterAdvanced(choices: choices, filter: $filter)
        }
    }

    private func offers(_ field: TitleFilter.Field) -> Bool {
        if field == .season, !isAnime { return false }
        return (choices[field]?.count ?? 0) > 1 || !filter[field].isEmpty
    }

    /// The commands that act on the library rather than describing it, used
    /// once a month.
    private var actionsMenu: some View {
        Menu {
            Button(selection.isActive ? "Stop Selecting" : "Select Several…") {
                selection.isActive ? selection.end() : selection.begin()
            }
            Button("Find Collections…") { isProposingCollections = true }
            Button("Discover Collections…") { isDiscoveringCollections = true }
            Button("Smart Collections…") { isEditingSmartCollections = true }
            Button("Repair Episode Numbering…") { isScanningMergedSeries = true }
        } label: {
            Image(systemName: "ellipsis.circle")
                .font(Theme.Glyph.md())
                .foregroundStyle(selection.isActive
                                 ? Theme.Palette.accent : Theme.Palette.textSecondary)
        }
        .labelledHelp("More options")
        .menuStyle(.borderlessButton)
        .fixedSize()
    }

    /// Whether anything, the search term included, is narrowing the grid.
    var isFiltered: Bool { !filter.isEmpty || !searchTerm.isEmpty }

    func clearFilters() {
        filter = .none
        // Was omitted once, so the one filter you can empty the grid with by
        // accident was the one Clear would not clear.
        shelfFilter = ""
    }
}

/// The bar's search field, the first and widest of the pills.
struct FilterSearchPill: View {
    @Binding var text: String
    let title: String
    @FocusState private var isFocused: Bool

    var body: some View {
        HStack(spacing: Theme.Space.sm) {
            Image(systemName: "magnifyingglass").foregroundStyle(Theme.Palette.textSecondary)
            TextField("Search \(title)…", text: $text)
                .textFieldStyle(.plain)
                .foregroundStyle(Theme.Palette.textPrimary)
                .focused($isFocused)
            if !text.isEmpty {
                Button { text = "" } label: { Image(systemName: "xmark.circle.fill") }
                    .buttonStyle(.plain)
                    .foregroundStyle(Theme.Palette.textMuted)
                    .accessibilityLabel("Clear the search")
            }
        }
        .font(Theme.Font.body)
        .padding(.horizontal, Theme.Space.lg)
        .frame(width: 280, height: FilterPillLabel.height)
        .background(Theme.Palette.surface, in: Capsule())
        .contentShape(Capsule())
        .onTapGesture { isFocused = true }
    }
}
