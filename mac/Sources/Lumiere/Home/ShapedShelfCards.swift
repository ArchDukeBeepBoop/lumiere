import SwiftUI
import LumiereKit

/// A home shelf of posters, or of the cards its libraries call for. See `CardStyle`.
struct StyledShelf: View {
    let row: ShapedShelf
    @State private var counts: [String: ShowCounts] = [:]
    @State private var members: [String: [LibraryEntry]] = [:]
    @AppStorage(Preference.cardStyles.name) private var stored = Preference.cardStyles.defaultValue
    @Environment(\.animeLibraryIds) private var animeLibraryIds

    var body: some View {
        Shelf(title: row.title, subtitle: row.subtitle, note: row.note, action: row.action,
              itemCount: row.entries.count,
              itemWidth: isPosters ? Theme.Art.shelfPosterWidth : Theme.Art.ticketWidth) {
            ForEach(row.entries) { entry in
                NavigationLink(value: DetailRoute.forEntry(entry)) {
                    if isPosters {
                        PosterCard(
                            entry: entry, serverURL: row.serverURL, pipeline: row.pipeline,
                            width: Theme.Art.shelfPosterWidth,
                            metadata: row.metadata(entry)
                        )
                    } else {
                        StyledCard(
                            entry: entry, style: style(entry),
                            counts: ContactSheet.showId(of: entry).flatMap { counts[$0] },
                            members: members[entry.id] ?? [],
                            serverURL: row.serverURL, pipeline: row.pipeline,
                            metadata: row.metadata(entry)
                        )
                    }
                }
                .buttonStyle(.plain)
            }
        }
        .task(id: Wanted(ids: row.entries.map(\.id), isPosters: isPosters)) {
            await readCounts()
            await readMembers()
        }
        .onLibraryChange { _ in await readCounts() }
    }

    private struct Wanted: Equatable {
        let ids: [String]
        let isPosters: Bool
    }

    /// Posters by the shelf's turn, or because everything on it is from a library set to them.
    private var isPosters: Bool {
        row.shape != .ticket || row.entries.allSatisfy { style($0) == .poster }
    }

    private func style(_ entry: LibraryEntry) -> CardStyle {
        CardStyle.style(for: entry.item, isAnime: entry.item.libraryId.map(animeLibraryIds.contains) ?? false,
                        stored: stored)
    }

    /// A failed read keeps the figures already shown.
    private func readCounts() async {
        guard !isPosters else { return }
        let shows = Set(row.entries.compactMap(ContactSheet.showId))
        guard let fresh = try? await row.repository.showCounts(showIds: Array(shows)), !Task.isCancelled,
              fresh != counts else { return }
        counts = fresh
    }

    /// One collection at a time: the server is asked for each. A failed one keeps its cover alone.
    private func readMembers() async {
        guard !isPosters else { return }
        for entry in row.entries where entry.item.itemType == .boxSet && members[entry.id] == nil {
            guard !Task.isCancelled else { return }
            if let inside = try? await row.repository.spines(collectionId: entry.id, limit: 40) {
                members[entry.id] = inside
            }
        }
    }
}
