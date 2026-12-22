import SwiftUI
import LumiereKit

/// The right-click menu a search result carries.
///
/// The same menu a library grid carries, because it is the same object and
/// search is the likeliest place to *find* a mis-scraped title. It used to be a
/// separate forty-line copy that happened to agree; now it cannot disagree.
extension SearchView {

    var entryContext: EntryActionContext {
        EntryActionContext(
            app: app,
            repository: repository,
            // The changed title, swapped into its own place. Re-running the
            // search re-ranked it on its new name, so an Identify moved it or
            // dropped it from the results. See `InPlace`.
            refreshRow: { id in await refreshResult(id: id) }
        )
    }

    func refreshResult(id: String) async {
        guard let fresh = try? await repository.entry(id: id) else { return }
        InPlace.swap(fresh, in: &localResults)
        InPlace.swap(fresh, in: &serverResults)
    }

    func actions(for entry: LibraryEntry) -> MetadataActions? {
        entryState.actions(
            for: entry,
            in: entryContext,
            extras: EntryActionExtras(
                beginSelection: { selection.begin(with: $0) },
                deleteCollection: { deleteCollectionTarget = $0 }
            )
        )
    }
}
