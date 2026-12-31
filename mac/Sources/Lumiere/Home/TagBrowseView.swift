import SwiftUI
import LumiereKit

/// A tag clicked on a title's page: every film and show that shares it
/// (2026-12-21). Its own small screen rather than a mode of the genre wall —
/// a tag is answered by the server in one read, not paged from the cache.
struct TagRoute: Hashable {
    let name: String
}

struct TagBrowseView: View {
    let tag: String
    let repository: LibraryRepository
    let pipeline: ImagePipeline
    let serverURL: URL

    @Environment(AppModel.self) private var app: AppModel?
    /// Nil until the server answers; a failure is its own state, never "none".
    @State private var entries: [LibraryEntry]?
    @State private var failed = false
    /// The library picked in the header; this visit's only.
    @State private var library: String?
    @AppStorage(Preference.seeAllPosterWidth.name) private var cardWidth = Preference.seeAllPosterWidth.defaultValue
    @State private var libraryOrder: [(id: String, name: String)] = []
    @State private var entryActions = EntryActionState()

    private var columns: [GridItem] { SeeAllCard.columns(cardWidth) }
    private var allSections: [LibraryGrouping.Section] {
        LibraryGrouping.sections(entries: entries ?? [], order: libraryOrder)
    }

    var body: some View {
        ScrollView {
            LazyVStack(alignment: .leading, spacing: Theme.Space.lg) {
                SeeAllHeader(title: tag, subtitle: subtitle, sections: allSections, library: $library, card: .poster)
                content
            }
            .padding(.vertical, Theme.Space.xl)
        }
        .polishedScrolling()
        .keepsPlace("tag:\(tag)")
        .discreetNavigationTitle(tag)
        .entryActions(entryActions, in: actionContext)
        .task(id: tag) { await load() }
    }

    @ViewBuilder
    private var content: some View {
        if failed, entries == nil {
            EmptyStateView(reason: .empty(icon: "wifi.exclamationmark",
                                          title: "Couldn’t reach the server for this tag", detail: nil))
                .padding(.vertical, Theme.Space.xxxl)
        } else if let entries, entries.isEmpty {
            EmptyStateView(reason: .empty(icon: "tag", title: "Nothing else shares \(tag)", detail: nil))
                .padding(.vertical, Theme.Space.xxxl)
        } else if entries == nil {
            ProgressView().frame(maxWidth: .infinity).padding(.vertical, Theme.Space.xxl)
        } else {
            let sections = LibraryGrouping.showing(library, of: allSections)
            ForEach(sections) { section in
                if allSections.count > 1 {
                    ShelfTitleCard(title: section.name, subtitle: "\(section.entries.count) tagged \(tag)")
                }
                LazyVGrid(columns: columns, spacing: Theme.Space.xl) {
                    ForEach(section.entries) { entry in
                        NavigationLink(value: DetailRoute.forEntry(entry)) {
                            PosterCard(entry: entry, serverURL: serverURL, pipeline: pipeline,
                                       width: CGFloat(cardWidth),
                                       metadata: entryActions.actions(for: entry, in: actionContext))
                        }
                        .buttonStyle(.plain)
                    }
                }
                .padding(.horizontal, Theme.Space.shelfInset)
            }
        }
    }

    private var subtitle: String? {
        guard let entries, !entries.isEmpty else { return nil }
        return entries.count == 1 ? "1 title" : "\(entries.count) titles"
    }

    private var actionContext: EntryActionContext {
        EntryActionContext(app: app, repository: repository, refreshRow: refreshRow)
    }

    private func refreshRow(id: String) async {
        guard let fresh = (try? await repository.entriesById([id]))?.first, var shown = entries else { return }
        if InPlace.swap(fresh, in: &shown) { entries = shown }
    }

    private func load() async {
        if libraryOrder.isEmpty {
            libraryOrder = LibraryOrdering.sorted((try? await repository.libraries()) ?? [], id: \.id)
                .map { (id: $0.id, name: $0.name) }
        }
        do {
            entries = try await repository.entriesTagged(tag)
            failed = false
        } catch {
            // Kept apart from an empty answer: the page says the server was
            // unreachable rather than that nothing shares the tag.
            failed = true
        }
    }
}
