import SwiftUI
import LumiereKit

/// Keeping search results. A search lasted only as long as the page; leave it
/// and what it turned up was gone. Save keeps the titles (all of them, or the
/// selected ones), and the saved list sits above Recent whenever the field is
/// empty. See `SavedSearches`.
extension SearchView {

    /// Results by kind, in the order they are most often wanted.
    static func grouped(_ entries: [LibraryEntry]) -> [(title: String, entries: [LibraryEntry], wide: Bool)] {
        let kinds: [(String, Set<JellyfinItem.ItemType>, Bool)] = [
            ("Shows", [.series], false), ("Films", [.movie], false),
            ("Collections", [.boxSet], false), ("Episodes", [.episode], true),
        ]
        var used = Set<String>()
        var out: [(title: String, entries: [LibraryEntry], wide: Bool)] = []
        for (title, types, wide) in kinds {
            let found = entries.filter { types.contains($0.item.itemType) }
            used.formUnion(found.map(\.id))
            if !found.isEmpty { out.append((title, found, wide)) }
        }
        let rest = entries.filter { !used.contains($0.id) }
        if !rest.isEmpty { out.append(("More", rest, false)) }
        return out
    }

    var resultsHeader: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            SearchNamesRow(term: query, repository: repository)
            HStack(spacing: Theme.Space.md) {
                Text(countLabel)
                    .font(Theme.Font.caption)
                    .foregroundStyle(Theme.Palette.textMuted)
                Spacer()
                saveButton
            }
            .padding(.horizontal, Theme.Space.xxl)
        }
    }

    private var saveButton: some View {
        let selected = selection.isActive ? selection.ids : []
        let isSaved = savedVersion >= 0 && SavedSearches.saved(term: query) != nil
        let label = !selected.isEmpty ? "Save \(selected.count) Selected"
                  : isSaved ? "Saved. Save Again" : "Save Results"
        return Button {
            SavedSearches.save(term: query, itemIds: SavedSearches.idsToKeep(results: results.map(\.id), selected: selected))
            savedVersion += 1
        } label: {
            Label(label, systemImage: isSaved && selected.isEmpty ? "bookmark.fill" : "bookmark")
                .font(Theme.Font.caption)
        }
        .buttonStyle(.plain)
        .foregroundStyle(Theme.Palette.textSecondary)
        .keyboardShortcut("s", modifiers: .command)
        .labelledHelp("Keep these results under \"\(query)\", to come back to from Search (⌘S)")
    }

    func open(_ saved: SavedSearch) {
        savedEntries = []
        savedLoadFailed = nil
        openSaved = saved
    }

    func deleteSaved(_ saved: SavedSearch) {
        SavedSearches.remove(id: saved.id)
        if openSaved?.id == saved.id { openSaved = nil }
        savedVersion += 1
    }

    @ViewBuilder
    func savedPage(_ saved: SavedSearch) -> some View {
        Group {
            switch savedLoadFailed {
            case .none:
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            case .some(true):
                EmptyStateView(reason: .empty(icon: "exclamationmark.triangle", title: "Couldn't read these titles",
                                              detail: "The library didn’t answer. The saved search is kept. Try again."))
            case .some(false):
                withSearchSelection(resultsGrid(savedEntries) { savedHeader(saved) }, all: savedEntries.map(\.id))
            }
        }
        .task(id: saved.id) {
            do {
                savedEntries = try await repository.savedSearchEntries(saved)
                savedLoadFailed = false
            } catch {
                Diagnostics.log("[search] saved search unreadable: \(error)")
                savedLoadFailed = true
            }
        }
    }

    private func savedHeader(_ saved: SavedSearch) -> some View {
        let gone = saved.itemIds.count - savedEntries.count
        return VStack(alignment: .leading, spacing: Theme.Space.xs) {
            HStack(spacing: Theme.Space.md) {
                Button { openSaved = nil } label: {
                    Label("Search", systemImage: "chevron.left").font(Theme.Font.caption)
                }
                .buttonStyle(.plain)
                .foregroundStyle(Theme.Palette.textSecondary)
                Spacer()
                Button("Search Again") { query = saved.term }
                    .buttonStyle(.link).font(Theme.Font.caption)
                Button("Delete") { deleteSaved(saved) }
                    .buttonStyle(.link).font(Theme.Font.caption)
            }
            Text(saved.term)
                .font(Theme.Font.sectionHeader)
                .foregroundStyle(Theme.Palette.textPrimary)
            Text("\(savedEntries.count) title\(savedEntries.count == 1 ? "" : "s") · saved "
                 + saved.savedAt.formatted(date: .abbreviated, time: .omitted)
                 + (gone > 0 ? " · \(gone) no longer here" : ""))
                .font(Theme.Font.caption)
                .foregroundStyle(Theme.Palette.textMuted)
        }
        .padding(.horizontal, Theme.Space.xxl)
    }
}

/// The saved searches, above Recent when the field is empty.
struct SavedSearchesList: View {
    /// Changes whenever the list does; read only to redraw.
    let version: Int
    let onOpen: (SavedSearch) -> Void
    let onDelete: (SavedSearch) -> Void

    var body: some View {
        let items = version >= 0 ? SavedSearches.all() : []
        if !items.isEmpty {
            VStack(alignment: .leading, spacing: Theme.Space.xs) {
                Text("Saved").font(Theme.Font.caption).foregroundStyle(Theme.Palette.textMuted)
                LazyVGrid(columns: [GridItem(.adaptive(minimum: 150), spacing: Theme.Space.sm)],
                          alignment: .leading, spacing: Theme.Space.sm) {
                    ForEach(items) { saved in
                        Button { onOpen(saved) } label: {
                            HStack(spacing: Theme.Space.xs) {
                                Image(systemName: "bookmark.fill").foregroundStyle(Theme.Palette.textMuted)
                                Text(saved.term).foregroundStyle(Theme.Palette.textPrimary).lineLimit(1)
                                Spacer(minLength: 0)
                                Text("\(saved.itemIds.count)").foregroundStyle(Theme.Palette.textMuted)
                            }
                            .font(Theme.Font.body)
                            .padding(.horizontal, Theme.Space.md)
                            .padding(.vertical, Theme.Space.sm)
                            .background(Theme.Palette.surface, in: Capsule())
                            .contentShape(Capsule())
                        }
                        .buttonStyle(.plain)
                        .contextMenu { Button("Delete Saved Search") { onDelete(saved) } }
                    }
                }
            }
            .frame(maxWidth: 720, alignment: .leading)
            .padding(.horizontal, Theme.Space.xxl)
            .padding(.bottom, Theme.Space.md)
        }
    }
}
