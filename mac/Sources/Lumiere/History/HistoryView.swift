import SwiftUI
import LumiereKit

/// Routes to the History page from Continue Watching's See All.
struct HistoryRoute: Hashable {}

/// Everything watched, as a list to manage rather than a wall to scroll
/// (2026-12-21): grouped by day, searchable, filtered by kind, and selectable
/// like Finder — click, ⇧-click, ⌘-click — so a run of it can be removed at
/// once. Removing erases the watch record (place and played state), on the
/// server and here; the file is untouched.
struct HistoryView: View {
    let repository: LibraryRepository
    let app: AppModel

    enum Filter: String, CaseIterable, Identifiable {
        case all = "All", films = "Films", episodes = "Episodes", unfinished = "Unfinished", finished = "Finished"
        var id: String { rawValue }

        func keeps(_ entry: LibraryEntry) -> Bool {
            switch self {
            case .all: true
            case .films: entry.item.type == "Movie"
            case .episodes: entry.item.type == "Episode"
            case .unfinished: !(entry.userData?.played ?? false)
            case .finished: entry.userData?.played ?? false
            }
        }
    }

    /// Nil until read. A read that fails later keeps what is shown.
    @State private var entries: [LibraryEntry]?
    @State private var failed = false
    @State private var query = ""
    @State private var selection = Set<String>()
    @State private var confirming: [String] = []
    /// While several go, the list is read once at the end rather than after each.
    @State private var isRemoving = false
    @AppStorage("historyFilter") private var filter: Filter = .all

    var body: some View {
        VStack(alignment: .leading, spacing: Theme.Space.md) {
            header
            if failed, entries == nil {
                EmptyStateView(reason: .empty(icon: "exclamationmark.triangle",
                                              title: "Couldn’t read the history", detail: nil))
            } else if let entries {
                let groups = HistoryDays.group(shown(entries), now: Date(), calendar: .current)
                if groups.isEmpty {
                    EmptyStateView(reason: .empty(icon: "clock.arrow.circlepath",
                                                  title: query.isEmpty ? "Nothing watched yet" : "Nothing matches",
                                                  detail: nil))
                } else {
                    list(groups)
                }
            } else {
                ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .padding(.top, Theme.Space.xl)
        .discreetNavigationTitle("History")
        .task(id: app.isShowingPrivateLibraries) { await load() }
        .onLibraryChange { _ in if !isRemoving { await load() } }
        .onChange(of: app.isShowingPrivateLibraries) { entries = nil; selection = [] }
        .confirmationDialog(confirmTitle, isPresented: Binding(get: { !confirming.isEmpty },
                                                               set: { if !$0 { confirming = [] } })) {
            Button("Remove", role: .destructive) { let ids = confirming; confirming = []; remove(ids) }
            Button("Cancel", role: .cancel) { confirming = [] }
        } message: {
            Text("Their place and watched state are forgotten, here and on the server. The files stay.")
        }
    }

    private var header: some View {
        HStack(spacing: Theme.Space.md) {
            ShelfTitleCard(title: "History", subtitle: entries.map { "\($0.count) watched" })
            Spacer(minLength: 0)
            if !selection.isEmpty {
                Button("Remove \(selection.count) from History") { ask(Array(selection)) }
                    .foregroundStyle(Theme.Palette.accent)
                    .buttonStyle(.plain)
            }
            TextField("Search history", text: $query)
                .textFieldStyle(.roundedBorder)
                .frame(width: 200)
            Picker("Show", selection: $filter) {
                ForEach(Filter.allCases) { Text($0.rawValue).tag($0) }
            }
            .labelsHidden()
            .frame(width: 130)
        }
        .padding(.trailing, Theme.Space.shelfInset)
    }

    private func list(_ groups: [HistoryDays.Group]) -> some View {
        List(selection: $selection) {
            ForEach(groups) { group in
                Section(group.title) {
                    ForEach(group.entries) { entry in
                        HistoryRow(entry: entry).tag(entry.id)
                    }
                }
            }
        }
        .listStyle(.inset(alternatesRowBackgrounds: true))
        .keepsPlace("history", order: filter.rawValue, recording: query.isEmpty)
        .scrollContentBackground(.hidden)
        .contextMenu(forSelectionType: String.self) { ids in
            if ids.count == 1, let id = ids.first {
                Button("Play") { app.nowPlayingItemId = id }
                Button("Open") { NotificationCenter.default.post(name: .openDetail, object: id) }
                ShowInFinderCommand(app: app, items: (entries ?? []).filter { $0.id == id }.map(\.item))
                Divider()
            }
            Button(ids.count == 1 ? "Remove from History" : "Remove \(ids.count) from History") { ask(Array(ids)) }
        } primaryAction: { ids in
            if let id = ids.first { NotificationCenter.default.post(name: .openDetail, object: id) }
        }
        .onDeleteCommand { ask(Array(selection)) }
        .padding(.horizontal, Theme.Space.shelfInset)
    }

    private var confirmTitle: String {
        confirming.count == 1 ? "Remove this from your history?" : "Remove \(confirming.count) from your history?"
    }

    private func shown(_ entries: [LibraryEntry]) -> [LibraryEntry] {
        let words = SearchKey.tokens(in: query)
        return entries.filter { entry in
            guard filter.keeps(entry) else { return false }
            guard !words.isEmpty else { return true }
            let key = SearchKey.key(name: entry.item.name, seriesName: entry.item.seriesName, path: entry.item.path)
            return words.allSatisfy { key.contains($0) }
        }
    }

    /// One asks without a dialog; several ask first.
    private func ask(_ ids: [String]) {
        guard !ids.isEmpty else { return }
        if ids.count == 1 { remove(ids) } else { confirming = ids }
    }

    private func remove(_ ids: [String]) {
        Task {
            isRemoving = true
            for id in ids { await app.clearWatchHistory(itemId: id) }
            isRemoving = false
            selection.subtract(ids)
            await load()
        }
    }

    private func load() async {
        do {
            entries = try await repository.history()
            failed = false
        } catch {
            failed = true
        }
    }
}
