import SwiftUI
import LumiereKit

/// The private room's Collections shelf on Home, whichever layout draws it.
/// Its own store, emptied when the room closes. See `RoomShared`.
@MainActor
@Observable
final class RoomCollections {
    static let shared = RoomCollections()

    private(set) var entries: [LibraryEntry] = []
    private var room = 0

    static let shelfLength = 24

    /// A failed read keeps the shelf as it was.
    func load(repository: LibraryRepository) async {
        let asked = room
        guard let fresh = try? await repository.roomCollections(limit: Self.shelfLength), asked == room else { return }
        if entries != fresh { entries = fresh }
    }

    func clearForRoomChange() {
        room += 1
        entries = []
    }
}

struct RoomCollectionsRoute: Hashable {}

/// See All for that shelf: every collection in the room, by name.
struct RoomCollectionsView: View {
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL

    @Environment(AppModel.self) private var app: AppModel?
    @State private var entries: [LibraryEntry] = []
    @State private var entryActions = EntryActionState()
    /// The library picked in the header; this visit's only.
    @State private var library: String?
    @AppStorage(Preference.seeAllPosterWidth.name) private var cardWidth = Preference.seeAllPosterWidth.defaultValue

    private var sections: [LibraryGrouping.Section] {
        LibraryGrouping.sections(entries: entries, order: (app?.visibleLibraries ?? []).map { ($0.id, $0.name) })
    }
    /// One run by name, whichever libraries they are from.
    private var shown: [LibraryEntry] {
        let ids = Set(LibraryGrouping.showing(library, of: sections).flatMap(\.entries).map(\.id))
        return entries.filter { ids.contains($0.id) }
    }

    private var context: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: { _ in await load() })
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Theme.Space.lg) {
                SeeAllHeader(title: "Collections", subtitle: entries.isEmpty ? nil : "\(entries.count) collections",
                             sections: sections, library: $library, card: .poster)
                LazyVGrid(
                    columns: SeeAllCard.columns(cardWidth),
                    spacing: Theme.Space.xl
                ) {
                    ForEach(shown) { entry in
                        NavigationLink(value: DetailRoute.forEntry(entry)) {
                            PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                                       width: CGFloat(cardWidth),
                                       metadata: entryActions.actions(for: entry, in: context))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, Theme.Space.shelfInset)
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .polishedScrolling()
        .keepsPlace("collections")
        .discreetNavigationTitle("Collections")
        .entryActions(entryActions, in: context)
        .task { await load() }
        .onLibraryChange { _ in await load() }
    }

    private func load() async {
        guard let fresh = try? await repository.roomCollections() else { return }
        entries = fresh.sorted { $0.item.name.localizedStandardCompare($1.item.name) == .orderedAscending }
    }
}
