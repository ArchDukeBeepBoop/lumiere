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
        entries = fresh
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

    private var context: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: { _ in await load() })
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Theme.Space.lg) {
                ShelfTitleCard(title: "Collections", subtitle: entries.isEmpty ? nil : "\(entries.count) collections")
                LazyVGrid(
                    columns: [GridItem(.adaptive(minimum: Theme.Art.shelfPosterWidth), spacing: Theme.Space.tileGap, alignment: .top)],
                    spacing: Theme.Space.xl
                ) {
                    ForEach(entries) { entry in
                        NavigationLink(value: DetailRoute.forEntry(entry)) {
                            PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                                       width: Theme.Art.shelfPosterWidth,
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
