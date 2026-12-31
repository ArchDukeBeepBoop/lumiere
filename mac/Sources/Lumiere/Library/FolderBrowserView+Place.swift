import SwiftUI
import LumiereKit

/// Keeping the folder view's place: the folder open in each library, and how
/// far down each folder was scrolled. See `keepsPlace`.
extension FolderBrowserView {

    /// The first time the view appears at the top of a library, it goes back
    /// to the folder it was last in; every move after that is remembered.
    func pathChanged(initial: Bool) {
        if initial {
            let kept = PagePlace.memory.path(library: libraryId)
            if !kept.isEmpty { path = kept.map { (id: $0.id, name: $0.name) } }
        } else {
            PagePlace.memory.remember(path: path.map { .init(id: $0.id, name: $0.name) }, library: libraryId)
        }
    }

    var placeKey: String {
        FolderPlaceMemory.key(library: libraryId, folder: currentId, layout: viewMode.rawValue)
    }

    /// For a wall's or list's scroll view. Not while searching: a filtered
    /// list's offset is not the folder's.
    func keepingPlace(_ scroll: some View) -> some View {
        scroll.keepsPlace(placeKey, recording: shelfFilter.isEmpty)
    }

    // MARK: - Reading

    /// Reads the folder. The spinner, the search and the selection reset only
    /// for a folder just opened: a video closing sends several changes, and each
    /// used to replace the page with a spinner and leave it at the top.
    func load() async {
        let id = currentId
        let isOpening = loadedId != id
        if isOpening {
            isLoading = true
            shelfFilter = ""
            // Acting on things you can no longer see is not a selection.
            selection.end()
        }
        // A library's own id is a view id, and nothing is filed under it.
        let fresh = try? await (path.isEmpty
            ? repository.libraryRootChildren(libraryId: libraryId)
            : repository.folderChildren(parentId: id))
        guard id == currentId, !Task.isCancelled else { return }
        guard let fresh else {
            isLoading = false
            // No answer is not an empty folder: what is on screen stays.
            if isOpening { entries = [] }
            app?.report("Couldn’t read this folder.")
            return
        }
        // Before the folder is shown, or its tiles would change size a moment later.
        await readContents(of: fresh)
        guard id == currentId, !Task.isCancelled else { return }
        isLoading = false
        loadedId = id
        if fresh != entries { entries = fresh }
        let names = SharedName(fresh.filter { !$0.item.isFolder }.map(fileTitle))
        if names != shared { shared = names }
        // Only meaningful at the root: an empty subfolder really is empty.
        neverSynced = fresh.isEmpty && path.isEmpty
        await readSiblings()
    }

    /// What each folder holds. A read that failed leaves what was known: the tile is then plain, not wrong.
    func readContents(of listing: [LibraryEntry]) async {
        let folders = listing.filter(\.item.isFolder)
        guard !folders.isEmpty, let read = try? await repository.folderContents(libraryId: libraryId, of: folders) else { return }
        var now = contents
        for folder in folders { now[folder.id] = read[folder.id] }
        if now != contents { contents = now }
    }

    private func readSiblings() async {
        guard let open = path.last else { siblings = []; return }
        let parent = path.count > 1 ? path[path.count - 2].id : libraryId
        if siblings.contains(where: { $0.id == open.id }), columnCache[parent] == nil { return }
        guard let beside = try? await columnRows(parent), path.last?.id == open.id else { return }
        siblings = beside.filter(\.item.isFolder)
    }

    /// The folder before or after the open one, in the order the page above lists them.
    func sibling(_ step: Int) -> LibraryEntry? {
        let listed = arrangement.sorted(siblings, contents: contents, name: { displayName($0) })
        guard let at = listed.firstIndex(where: { $0.id == path.last?.id }), listed.indices.contains(at + step) else { return nil }
        return listed[at + step]
    }

    /// Everything in the open folder, at any depth.
    var here: FolderContents {
        FolderContents(folders: entries.filter(\.item.isFolder), files: entries.filter { !$0.item.isFolder }, inside: contents)
    }

    /// A video from here or below, picked by chance.
    func playAny() async {
        guard let all = try? await repository.filesBelow(libraryId: libraryId, folderId: currentId), let one = all.randomElement() else {
            app?.report("Couldn’t read this folder.")
            return
        }
        play(one)
    }

    /// Reads the open panes again in place. Emptying them left spinners: they
    /// are only filled when the path changes.
    func refreshColumns() async {
        let open = columnParents
        columnCache = columnCache.filter { open.contains($0.key) }
        for parent in open where columnCache[parent] != nil {
            guard let rows = try? await columnRows(parent) else { continue }
            if columnCache[parent] != rows { columnCache[parent] = rows }
        }
    }
}
