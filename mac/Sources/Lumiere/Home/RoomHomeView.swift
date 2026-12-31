import SwiftUI
import LumiereKit

/// The private room's own Home. See `RoomLook`.
///
/// Built for short, regular visits rather than for selling the media: a quiet
/// header with a random pick and the way out, studios and genres as ways in,
/// then a dense wall of what was added last. No hero, no backdrop, and no
/// Continue Watching on display — what you were in the middle of is exactly
/// what should not be the first thing on the screen.
struct RoomHomeView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL
    let app: AppModel
    /// Changes when a menu command (Identify, Edit, Refresh) has changed a title.
    /// The wall is this view's own read, so without it an identified title kept
    /// its old poster and name until the room was left.
    let reloadToken: Int
    /// The shared right-click menu: Identify, Edit, Refresh and the rest. Required,
    /// not defaulted — the first version had none, and Identify vanished from the
    /// room, the one place re-identifying by hand matters most.
    let actions: (LibraryEntry) -> MetadataActions?

    @State private var entries: [LibraryEntry] = []
    @State private var studios: [GenreTally] = []
    @State private var genres: [GenreTally] = []
    @State private var limit = Self.page
    @State private var isLoading = true
    @State private var exhausted = false
    @State var filter = RoomFilter.initial
    @State private var isEditingSmart = false
    @State private var loadNumber = 0
    @AppStorage(Preference.roomStaleDays.name) private var staleDays = Preference.roomStaleDays.defaultValue
    /// The Collections and Playlists shelves on the room's main view. See
    /// RoomHomeView+Shelves.swift.
    @State var collectionShelf: [LibraryEntry] = []
    @State var playlistShelf: [LibraryEntry] = []

    private static let page = 60
    private static let tileWidth: CGFloat = 132

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: Theme.Space.xxl) {
                header
                filterBar
                if filter != .collections, filter != .playlists {
                    if !studios.isEmpty { chipRow("Studios", studios, isStudio: true) }
                    if !genres.isEmpty { chipRow("Genres", genres, isStudio: false) }
                }
                if filter == .recent { shelves }
                wall
            }
            .padding(.horizontal, Theme.Space.shelfInset)
            .padding(.vertical, Theme.Space.xxl)
        }
        .keepsPlace(placeKey, order: placeKey)
        .task(id: "\(app.homeReloadToken)-\(reloadToken)") { await load() }
        .onChange(of: filter) { limit = Self.page; Task { await load() } }
        .onReceive(NotificationCenter.default.publisher(for: .playlistsChanged)) { _ in
            if filter == .playlists || filter == .recent { Task { await load() } }
        }
        .sheet(isPresented: $isEditingSmart) {
            if let client = app.client {
                SmartCollectionsSheet(client: client, roomLibraryId: app.visibleLibraries.first?.id) { changed in
                    isEditingSmart = false
                    if changed { Task { await collectionsChanged() } }
                }
            }
        }
    }

    private var header: some View {
        HStack(alignment: .firstTextBaseline, spacing: Theme.Space.md) {
            VStack(alignment: .leading, spacing: Theme.Space.xxs) {
                Text("PRIVATE")
                    .font(Theme.Font.caption.weight(.semibold))
                    .tracking(1.6)
                    .foregroundStyle(Theme.Palette.textMuted)
                Text(filter == .recent ? "Recently Added" : filter.title)
                    .font(Theme.Font.title)
                    .foregroundStyle(Theme.Palette.textPrimary)
            }
            Spacer()
            if filter == .playlists, app.client != nil {
                Button { app.choosePlaylistToImport() } label: {
                    Label("Import VLC Playlist…", systemImage: "square.and.arrow.down")
                }
                .controlSize(.large)
            }
            if filter == .collections, app.client != nil {
                Button { isEditingSmart = true } label: {
                    Label("Smart Collections…", systemImage: "gearshape.2")
                }
                .controlSize(.large)
            }
            Button { Task { await pickRandom() } } label: {
                Label("Random", systemImage: "shuffle")
            }
            .controlSize(.large)
            Button { Task { await app.leaveRoom() } } label: {
                Label("Leave", systemImage: "eye")
            }
            .controlSize(.large)
            .help("Leave the private room (⌃⌘H hides it from any app)")
        }
    }

    /// Recent, Continue Watching, then each of the room's libraries.
    private var placeKey: String { "home:\(filter)" }

    private var filterBar: some View {
        let libraries = app.visibleLibraries.map { (id: $0.id, name: $0.name) }
        return Picker("Show", selection: $filter) {
            ForEach(RoomFilter.options(libraries: libraries), id: \.self) { Text($0.title).tag($0) }
        }
        .pickerStyle(.segmented)
        .labelsHidden()
        .fixedSize()
    }

    private func chipRow(_ title: String, _ items: [GenreTally], isStudio: Bool) -> some View {
        VStack(alignment: .leading, spacing: Theme.Space.sm) {
            Text(title)
                .font(Theme.Font.sectionHeader)
                .foregroundStyle(Theme.Palette.textSecondary)
            ScrollView(.horizontal, showsIndicators: false) {
                HStack(spacing: Theme.Space.sm) {
                    ForEach(items, id: \.name) { item in
                        NavigationLink(value: GenreRoute(name: item.name, isStudio: isStudio)) {
                            HStack(spacing: Theme.Space.xs) {
                                Text(item.name).foregroundStyle(Theme.Palette.textPrimary)
                                Text("\(item.count)").foregroundStyle(Theme.Palette.textMuted)
                                    .monospacedDigit()
                            }
                            .font(Theme.Font.captionLarge)
                            .padding(.horizontal, Theme.Space.md)
                            .padding(.vertical, Theme.Space.sm)
                            .background(Theme.Palette.surface, in: Capsule())
                            .overlay(Capsule().strokeBorder(Theme.Palette.border))
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var wall: some View {
        if entries.isEmpty {
            if isLoading {
                ProgressView().frame(maxWidth: .infinity)
            } else {
                Text("Nothing in the private libraries yet.")
                    .font(Theme.Font.body)
                    .foregroundStyle(Theme.Palette.textSecondary)
            }
        } else if filter == .continueWatching {
            // Recent first; older below, under their own heading. See `StaleResume`.
            let parts = StaleResume.split(entries, days: staleDays)
            grid(parts.current)
            if !parts.older.isEmpty {
                Text("Left a while ago")
                    .font(Theme.Font.sectionHeader)
                    .foregroundStyle(Theme.Palette.textSecondary)
                    .padding(.top, Theme.Space.lg)
                grid(parts.older)
            }
        } else {
            grid(entries)
        }
        if !entries.isEmpty {
            if !exhausted {
                Button("Show More") { Task { limit += Self.page; await load() } }
                    .frame(maxWidth: .infinity)
            }
        }
    }

    private func grid(_ shown: [LibraryEntry]) -> some View {
        LazyVGrid(columns: [GridItem(.adaptive(minimum: Self.tileWidth), spacing: Theme.Space.tileGap)],
                  alignment: .leading, spacing: Theme.Space.xl) {
            ForEach(shown) { entry in
                // A playlist opens its list of titles, not a title page.
                if filter == .playlists {
                    NavigationLink(value: RoomPlaylistRoute(id: entry.id, name: entry.item.name)) {
                        PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline, width: Self.tileWidth,
                                   metadata: actions(entry))
                    }
                    .buttonStyle(.plain)
                } else {
                    NavigationLink(value: DetailRoute.forEntry(entry)) {
                        PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline, width: Self.tileWidth,
                                   metadata: actions(entry))
                    }
                    .buttonStyle(.plain)
                }
            }
        }
    }

    /// A failed read keeps what is on screen: no answer is not an empty room.
    private func load() async {
        // Numbered, so only the newest read is shown — an earlier one landing
        // last put the other room's titles on this wall — and only a read made
        // while the database answers for the room. See `RoomScope`.
        loadNumber += 1
        let mine = loadNumber
        guard RoomScope.matches(inRoom: true, databaseRoom: await repository.roomLibraryIds) else { return }
        isLoading = true
        defer { isLoading = false }
        // As long as it was, or there is nothing down there to go back to.
        if entries.isEmpty { limit = max(limit, PagePlace.memory.count(PagePlace.key(placeKey, inRoom: true))) }
        let fetched = try? await fetch()
        guard mine == loadNumber else { return }
        if let fetched {
            entries = fetched
            exhausted = fetched.count < limit
            PagePlace.memory.remember(count: limit, for: PagePlace.key(placeKey, inRoom: true))
        } else {
            app.report("Couldn't read the private libraries. Showing what was there before.")
        }
        if filter == .recent { await loadShelves() }
        let library = filter.libraryId
        let studioTallies = try? await repository.studioTallies(libraryId: library)
        let genreTallies = try? await repository.genreTallies(libraryId: library)
        guard mine == loadNumber else { return }
        if let studioTallies { studios = RoomLook.chips(studioTallies) }
        if let genreTallies { genres = RoomLook.chips(genreTallies) }
    }

    private func fetch() async throws -> [LibraryEntry] {
        switch filter {
        case .recent:
            return try await repository.entries(
                types: [.movie, .series, .video], sort: .latestContent, descending: true, limit: limit)
        case .continueWatching:
            return try await repository.resumeEntries(limit: limit)
        case .collections:
            return try await repository.entries(types: [.boxSet], sort: .title, descending: false, limit: limit)
        case .playlists:
            guard let client = app.client else { return [] }
            let serverId = client.session.serverId
            return try await client.roomPlaylists().map {
                LibraryEntry(item: ItemRecord(from: $0, serverId: serverId, syncedAt: Date()), userData: nil)
            }
        case .library(let id, _):
            return try await repository.entries(
                types: [.movie, .series, .video], sort: .latestContent, descending: true,
                libraryId: id, limit: limit)
        }
    }

    /// A collection made on the server reaches the cache with its library's
    /// next read, so the room's libraries are read before the wall is.
    private func collectionsChanged() async {
        for library in app.visibleLibraries {
            do { try await repository.syncLibrary(id: library.id, mode: .incremental) } catch {
                app.report("Couldn't read \(library.name) again. The new collection appears with the next sync.")
            }
        }
        await load()
    }

    private func pickRandom() async {
        guard let entry = try? await repository.randomPlayable() else {
            app.report("Nothing unwatched left to pick from.")
            return
        }
        // Plays at once: in the room, a pick is for watching, not for browsing to.
        app.nowPlayingItemId = entry.id
    }
}

/// One of the room's playlists, opened in the playlist browser. See `RoomFilter.playlists`.
struct RoomPlaylistRoute: Hashable {
    let id: String
    let name: String
}
