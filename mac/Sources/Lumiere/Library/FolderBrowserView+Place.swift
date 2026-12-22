import SwiftUI
import LumiereKit

/// Keeping the folder view's place: the folder open in each library, and how
/// far down each folder was scrolled. See `FolderPlaceMemory`.
@MainActor
enum FolderPlace {
    static var memory = FolderPlaceMemory()
}

extension FolderBrowserView {

    /// The first time the view appears at the top of a library, it goes back
    /// to the folder it was last in; every move after that is remembered.
    func pathChanged(initial: Bool) {
        if initial {
            let kept = FolderPlace.memory.path(library: libraryId)
            if !kept.isEmpty { path = kept.map { (id: $0.id, name: $0.name) } }
        } else {
            FolderPlace.memory.remember(path: path.map { .init(id: $0.id, name: $0.name) }, library: libraryId)
        }
    }

    var placeKey: String {
        FolderPlaceMemory.key(library: libraryId, folder: currentId, layout: viewMode.rawValue)
    }

    /// For a wall or list's scroll view: remembers the offset as it scrolls,
    /// and puts it back when the folder's contents appear. Not while searching:
    /// a filtered list's offset is not the folder's.
    func keepingPlace(_ scroll: some View) -> some View {
        scroll
            .scrollPosition($scrollPlace)
            .onScrollGeometryChange(for: Double.self, of: { Double($0.contentOffset.y) }) { _, y in
                guard restoredPlace == placeKey, shelfFilter.isEmpty else { return }
                FolderPlace.memory.remember(offset: y, for: placeKey)
            }
            .onAppear {
                let key = placeKey
                if let y = FolderPlace.memory.offset(key), shelfFilter.isEmpty {
                    scrollPlace.scrollTo(y: y)
                } else {
                    scrollPlace.scrollTo(edge: .top)
                }
                // After the jump lands, so the jump itself is not recorded as 0.
                Task { @MainActor in restoredPlace = key }
            }
    }
}

/// A scroll view that keeps its own place under `key`, for views that have no
/// single scroll position of the folder view's to share — each column pane,
/// and the row of panes itself. The key changes as a pane shows another folder,
/// and the place follows it.
struct KeepsScrollPlace<Content: View>: View {
    let key: String
    let axis: Axis
    /// Off while searching: a filtered list's offset is not the folder's.
    let recording: Bool
    @ViewBuilder let content: Content

    @State private var position = ScrollPosition()
    @State private var restored: String?

    var body: some View {
        content
            .scrollPosition($position)
            .onScrollGeometryChange(for: Double.self, of: {
                Double(axis == .vertical ? $0.contentOffset.y : $0.contentOffset.x)
            }) { _, offset in
                guard restored == key, recording else { return }
                FolderPlace.memory.remember(offset: offset, for: key)
            }
            .onChange(of: key, initial: true) { _, key in
                restored = nil
                let kept = FolderPlace.memory.offset(key) ?? 0
                if axis == .vertical { position.scrollTo(y: kept) } else { position.scrollTo(x: kept) }
                // After the jump lands, so the jump itself is not recorded as 0.
                Task { @MainActor in restored = key }
            }
    }
}
