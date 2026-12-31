import SwiftUI
import LumiereKit

/// "Show in Folder View": from any title to where it is in its library, pointed out.
extension AppModel {

    /// nil for what no folder view shows: a collection, music, and a library not in this room.
    func showInFolderView(_ item: ItemRecord) -> (() -> Void)? {
        guard repository != nil, let id = item.libraryId,
              visibleLibraries.contains(where: { $0.id == id && $0.holdsPlayableVideo }),
              !(item.path ?? "").isEmpty || item.itemType == .season || item.itemType == .series else { return nil }
        return { Task { await self.jumpToFolder(of: item) } }
    }

    private func jumpToFolder(of item: ItemRecord) async {
        guard let repository else { return }
        do {
            guard let jump = try await repository.folderJump(to: item) else {
                return report("\(item.name) is in no folder Lumiere has read yet.")
            }
            folderJump = jump
        } catch {
            report("Couldn’t read this library’s folders.")
        }
    }
}

/// The two ways to where a title is, for a menu written by hand.
struct WhereItIsCommands: View {
    let app: AppModel?
    let item: ItemRecord

    var body: some View {
        if let show = app?.showInFolderView(item) { Button("Show in Folder View", action: show) }
        ShowInFinderCommand(app: app, items: [item])
    }
}

extension ShellView {
    /// Opens the library a jump leads to, in folders whatever it is usually shown as.
    /// Any other way into a section ends that.
    func followingJumps(_ page: some View) -> some View {
        page
            .onChange(of: app.folderJump) {
                guard let jump = app.folderJump, let library = app.visibleLibraries.first(where: { $0.id == jump.libraryId }) else { return }
                path = NavigationPath()
                route = .library(id: library.id, name: library.name)
            }
            .onChange(of: app.pendingRoute) { if app.pendingRoute != nil { app.folderJump = nil } }
            .onChange(of: route) {
                if case .library(let id, _) = route, isShownByJump(id) { return }
                app.folderJump = nil
            }
    }

    func isShownByJump(_ libraryId: String) -> Bool { app.folderJump?.libraryId == libraryId }
}

extension FolderBrowserView {
    func followJump() {
        guard let jump = app?.folderJump, jump.libraryId == libraryId, jump.made != followed else { return }
        followed = jump.made
        shelfFilter = ""
        deepResults = nil
        path = jump.steps.map { (id: $0.id, name: $0.name) }
        pointedOut = jump.itemId
    }

    /// Brings what a jump leads to into view, once its folder has been read.
    func bringingIntoView(_ proxy: ScrollViewProxy, in folder: String? = nil, row: String?, _ page: some View) -> some View {
        page.task(id: "\(followed?.uuidString ?? "") \(folder ?? loadedId ?? "") \(row ?? "")") {
            guard let row, pointedOut != nil, (folder ?? loadedId) == currentId else { return }
            // After the page has put back where it was scrolled to.
            try? await Task.sleep(for: .seconds(Theme.Motion.base))
            guard !Task.isCancelled else { return }
            proxy.scrollTo(row, anchor: .center)
        }
    }

    @ViewBuilder
    func pointer(to entry: LibraryEntry, inRow: Bool = false) -> some View {
        if pointedOut == entry.id {
            RoundedRectangle(cornerRadius: Theme.Radius.badge)
                .strokeBorder(Theme.Palette.accent, lineWidth: inRow ? 2 : 3)
                // Around a tile, which has room beside it; inside a row, which has none.
                .padding(.horizontal, inRow ? Theme.Space.xs : -Theme.Space.sm)
                .padding(.vertical, inRow ? 0 : -Theme.Space.sm)
                .allowsHitTesting(false)
        }
    }
}
