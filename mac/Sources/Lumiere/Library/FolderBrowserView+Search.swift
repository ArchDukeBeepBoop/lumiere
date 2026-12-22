import SwiftUI
import LumiereKit

/// Search in folder mode: what you type finds files in this folder and every
/// folder below it, not only the ones on screen (2026-12-14). Folders still match
/// only where you are — a folder found three levels down is a place to go, which
/// the breadcrumb already does better.
extension FolderBrowserView {
    /// How long typing rests before the cache is asked. Short enough to feel live,
    /// long enough that a word typed quickly is one read, not one per letter.
    static let searchPause: Duration = .milliseconds(180)

    /// This folder's matches with the files found below it, each once.
    func withDeepResults(_ here: [LibraryEntry]) -> [LibraryEntry] {
        guard let deepResults else { return here }
        let found = Set(deepResults.map(\.id))
        return here.filter { $0.item.isFolder || !found.contains($0.id) } + deepResults
    }

    func searchBelow() async {
        let term = shelfFilter.trimmingCharacters(in: .whitespaces)
        guard !term.isEmpty else { deepResults = nil; return }
        try? await Task.sleep(for: Self.searchPause)
        guard !Task.isCancelled else { return }
        // A failed read keeps the plain filter of this folder rather than
        // showing nothing: no answer is not "no files". See `deepResults`.
        let found = try? await repository.filesBelow(
            libraryId: libraryId, folderId: path.isEmpty ? nil : currentId, matching: term)
        guard !Task.isCancelled else { return }
        deepResults = found
    }
}
