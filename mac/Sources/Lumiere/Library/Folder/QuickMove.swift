import SwiftUI
import LumiereKit

/// "Move To" as a menu of folders, for filing one video after another without the window.
struct QuickMove {
    /// Asked when the menu is built, not for every tile on screen.
    let choices: @MainActor () -> FolderChoices
    let move: (ItemRecord) -> Void

    @MainActor static var recent = RecentFolders()
}

struct QuickMoveMenu: View {
    let quick: QuickMove?
    let choose: () -> Void

    var body: some View {
        if let quick, case let choices = quick.choices(), !choices.isEmpty {
            Menu("Move To") {
                group("Recent", choices.recent, quick)
                group("Nearby", choices.near, quick)
                Button("Other Folder…", action: choose)
            }
        } else {
            Button("Move To…", action: choose)
        }
    }

    @ViewBuilder
    private func group(_ title: String, _ folders: [ItemRecord], _ quick: QuickMove) -> some View {
        if !folders.isEmpty {
            Section(title) {
                ForEach(folders, id: \.id) { folder in Button(folder.name) { quick.move(folder) } }
            }
        }
    }
}

extension FolderBrowserView {
    /// The folders these may go to in one click.
    func quickMove(_ items: [LibraryEntry]) -> QuickMove? {
        let movable = items.filter { FolderMove.canMove($0.item) }
        guard app?.client != nil, !movable.isEmpty else { return nil }
        return QuickMove(choices: {
            let near = kept.folders.value(for: .init(entries: entries, beside: siblings)) {
                [entries, siblings].flatMap { $0.filter(\.item.isFolder).sorted { $0.item.name.localizedStandardCompare($1.item.name) == .orderedAscending } }.map(\.item)
            }
            return FolderChoices(recent: QuickMove.recent.folders(in: libraryId), near: near, moving: movable.map(\.item))
        }, move: { folder in Task { await move(movable, into: folder.id, named: folder.name) } })
    }

    func rememberFolder(_ id: String) async {
        guard id != libraryId else { return }
        let folder = id.hasPrefix("/") ? ItemRecord.syntheticFolder(path: id, libraryId: libraryId) : try? await repository.entry(id: id)?.item
        if let folder { QuickMove.recent.used(folder, in: libraryId) }
    }
}
