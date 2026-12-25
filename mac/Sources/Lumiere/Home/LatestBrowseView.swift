import SwiftUI
import LumiereKit

/// Where "See All" on a Latest shelf goes.
///
/// A value on the shared navigation stack, like `GenreRoute`, so it pushes on top of
/// Home with a back button rather than replacing the section.
struct LatestRoute: Hashable {
    let libraryId: String
    let libraryName: String
}

/// The fifty most recent additions to one library.
///
/// See All used to open the whole library — the same destination as picking the
/// library itself — which made it a duplicate of something already on screen and
/// lost the one thing the shelf was about. A shelf called "Latest Anime" showing
/// twenty tiles should expand into *more of those*, in the same order, not into
/// 24,000 titles sorted by name.
///
/// Fifty rather than a paging wall, and the cap is the feature: "recent" stops
/// meaning anything a few screens down, and a fixed answer needs no paging, no
/// scroll restoration and no empty-page edge cases. Everything past it is what the
/// library grid is for, and the header says so.
struct LatestBrowseView: View {
    let libraryId: String
    let libraryName: String
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL

    @Environment(AppModel.self) private var app: AppModel?
    @State private var entries: [LibraryEntry] = []
    @State private var isLoading = true

    /// What a shelf's See All promises.
    static let limit = 50

    /// The library on show; nil is every one the room shows. Starts at the shelf's own.
    @State private var library: String?
    @State private var loadNumber = 0
    @AppStorage(Preference.seeAllPosterWidth.name) private var posterWidth = Preference.seeAllPosterWidth.defaultValue
    @AppStorage(Preference.seeAllFrameWidth.name) private var frameWidth = Preference.seeAllFrameWidth.defaultValue
    @AppStorage(Preference.homeVariedShelves.name) private var variedShelves = Preference.homeVariedShelves.defaultValue

    init(libraryId: String, libraryName: String, repository: LibraryRepository, pipeline: ImagePipeline, serverURL: URL) {
        self.libraryId = libraryId
        self.libraryName = libraryName
        self.repository = repository
        self.pipeline = pipeline
        self.serverURL = serverURL
        _library = State(initialValue: libraryId)
    }

    /// Loose videos keep the shape they had on the room's shelf. See `ShapedShelf`.
    private var card: SeeAllCard {
        app?.isShowingPrivateLibraries == true && variedShelves && ContactSheet.isMostlyVideos(entries) ? .frame : .poster
    }

    private var name: String? {
        guard let library else { return nil }
        return app?.visibleLibraries.first { $0.id == library }?.name ?? libraryName
    }
    private var title: String { name.map { "Latest \($0)" } ?? "Latest in Every Library" }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Theme.Space.lg) {
                header

                if entries.isEmpty, !isLoading {
                    empty
                } else {
                    LazyVGrid(columns: SeeAllCard.columns(card == .frame ? frameWidth : posterWidth), spacing: Theme.Space.xl) {
                        ForEach(entries) { entry in
                            NavigationLink(value: DetailRoute.forEntry(entry)) {
                                tile(entry)
                            }
                            .buttonStyle(.plain)
                        }
                    }
                    .padding(.horizontal, Theme.Space.shelfInset)
                }
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .polishedScrolling()
        .discreetNavigationTitle(title)
        .entryActions(entryActions, in: actionContext)
        .task { if entries.isEmpty { await load() } }
        .onChange(of: library) { entries = []; Task { await load() } }
        // Only a row we already show. Watch state does not decide what belongs
        // here — the date added does — so an unknown id is not this page's
        // business, and reloading for one would cost the reader their place in a
        // grid for a change they cannot see.
        .onLibraryChange { change in
            // A sync brought new rows in; one row cannot be refreshed into
            // existence. Everything else stays a single-row update, which is
            // what keeps the reader's place while a tick changes.
            guard let id = change.itemId else { return await load() }
            await refreshRow(id: id)
        }
    }

    private var header: some View {
        HStack(alignment: .lastTextBaseline, spacing: Theme.Space.md) {
            ShelfTitleCard(title: title, subtitle: entries.isEmpty ? nil : "\(entries.count) most recent")
            Spacer(minLength: 0)
            // Music has its own pages, and no Latest one.
            if let libraries = app?.visibleLibraries.filter({ $0.collectionType != "music" }), libraries.count > 1 {
                Picker("Library", selection: $library) {
                    Text("All libraries").tag(String?.none)
                    Divider()
                    ForEach(libraries, id: \.id) { Text($0.name).tag(String?.some($0.id)) }
                }
                .labelsHidden()
                .fixedSize()
            }
            SeeAllSizeSlider(card: card)
                // A new kind of card is a new slider, reading its own size.
                .id(card)
                .padding(.trailing, Theme.Space.shelfInset)
        }
    }

    @ViewBuilder
    private func tile(_ entry: LibraryEntry) -> some View {
        let metadata = entryActions.actions(for: entry, in: actionContext)
        if card == .frame {
            WideCard(entry: entry, serverURL: serverURL, pipeline: pipeline, width: CGFloat(frameWidth),
                     titleOverride: FolderTitle.title(for: entry, style: titleStyle, folderLibraryIds: folderLibraryIds),
                     metadata: metadata, onPlay: { app?.nowPlayingItemId = entry.id })
        } else {
            PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline, width: CGFloat(posterWidth),
                       metadata: metadata)
        }
    }

    @AppStorage("titleStyle") private var titleStyle: TitleStyle = .metadataTitle
    @Environment(\.folderLibraryIds) private var folderLibraryIds
    /// The shared right-click menu. See `EntryActionState`.
    @State private var entryActions = EntryActionState()

    private var actionContext: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: refreshRow)
    }

    /// Re-reads one row in place after a menu command writes to the server.
    private func refreshRow(id: String) async {
        guard let index = entries.firstIndex(where: { $0.id == id }),
              let fresh = (try? await repository.entriesById([id]))?.first
        else { return }
        entries[index] = fresh
    }

    private var empty: some View {
        // The shared empty state, so every empty page reads the same.
        EmptyStateView(reason: .empty(icon: "clock", title: "Nothing added to \(name ?? "your libraries") yet",
                                      detail: "New films and episodes appear here as the server finds them."))
            .padding(.vertical, Theme.Space.xxxl)
    }

    /// Numbered, so a slow answer for the library just left never lands on this one.
    private func load() async {
        loadNumber += 1
        let mine = loadNumber
        isLoading = true
        // The shelf's own loader, asked for more, so this is the shelf continued.
        let fresh = await HomeModel.latestTiles(
            repository: repository, libraryId: library,
            hidden: (try? await repository.hiddenShelfIds()) ?? [],
            target: Self.limit
        )
        guard mine == loadNumber else { return }
        isLoading = false
        // The loader gives nothing for a failed read too, so nothing replaces nothing only.
        if !fresh.isEmpty { entries = fresh }
    }
}
